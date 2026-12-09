package com.techindna.relay.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.enums.VerificationFlow;
import com.techindna.relay.service.mail.EmailService;
import com.techindna.relay.service.redis.VerificationTokenService;
import java.net.InetAddress;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.RestClient;

@SpringBootTest
@AutoConfigureMockMvc
class AuthResendLinkTest extends TestcontainersConfig {

    private static final String TOKEN_PREFIX = "auth:verification:";
    private static final String PENDING_PREFIX = "auth:pending:";
    private static final String NEW_EMAIL_PREFIX = "auth:new-email:";
    private static final String PASSWORD = "StrongPassword1!";
    private static final String CLIENT_IP = "203.0.113.42";
    private static final String USER_AGENT = "AuthResendLinkTest";
    private static final String EMAIL_MESSAGE = "A verification link has been sent to your email";
    private static final String UNLOCK_MESSAGE =
            "A verification link has been sent to your email to unlock your account";
    private static final String NO_PENDING = "No pending verification found for this email";
    private static final RequestPostProcessor FROM_CLIENT =
            request -> {
                request.setRemoteAddr(CLIENT_IP);
                return request;
            };

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private StringRedisTemplate redis;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private VerificationTokenService verificationTokenService;

    @MockitoSpyBean private EmailService emailService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
        redis.delete(redis.keys(TOKEN_PREFIX + "*"));
        redis.delete(redis.keys(PENDING_PREFIX + "*"));
        redis.delete(redis.keys(NEW_EMAIL_PREFIX + "*"));
    }

    @Test
    void resendsRegistrationLinkForUnverifiedAccount() throws Exception {
        JUser user = createUser(false, UserStatus.ACTIVE);

        resend("jdoe@example.com", null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(EMAIL_MESSAGE));

        String token = singleToken();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("REGISTER:" + user.getId());
        assertThat(redis.getExpire(TOKEN_PREFIX + token, TimeUnit.SECONDS))
                .isPositive()
                .isLessThanOrEqualTo(900);
        assertThat(redis.opsForValue().get(PENDING_PREFIX + "REGISTER:" + user.getId()))
                .isEqualTo(token);

        assertThat(latestEmail())
                .contains(
                        "jdoe@example.com",
                        "Verify your account",
                        "http://localhost:5173/verify/register/" + token,
                        CLIENT_IP,
                        "Lisbon",
                        USER_AGENT);

        assertThat(hostRepository.count()).isOne();
        assertEvent(EventLogSeverity.INFO, "[RESEND]: Verification link requested");
    }

    @Test
    void doesNotResendRegistrationLinkForVerifiedAccount() throws Exception {
        createUser(true, UserStatus.ACTIVE);

        resend("jdoe@example.com", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertThat(hostRepository.count()).isOne();
        assertSingleEvent(EventLogSeverity.MEDIUM, "[RESEND FAILED]: no pending verification");
    }

    @Test
    void unknownEmailIsForbiddenWithoutRevealingExistence() throws Exception {
        resend("unknown@example.com", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertNothingRecorded();
    }

    @Test
    void resendsLoginLinkWhenLoginIsPending() throws Exception {
        JUser user = createUser(true, UserStatus.ACTIVE);
        login();
        String previousToken = redis.opsForValue().get(PENDING_PREFIX + "LOGIN:" + user.getId());
        assertThat(previousToken).isNotNull();

        resend("jdoe@example.com", "login")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(EMAIL_MESSAGE));

        String token = redis.opsForValue().get(PENDING_PREFIX + "LOGIN:" + user.getId());
        assertThat(token).isNotNull().isNotEqualTo(previousToken);
        assertThat(redis.hasKey(TOKEN_PREFIX + previousToken)).isFalse();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("LOGIN:" + user.getId());

        assertThat(latestEmail())
                .contains(
                        "jdoe@example.com",
                        "Sign in to your account",
                        "http://localhost:5173/verify/login/" + token);

        assertEvent(EventLogSeverity.INFO, "[RESEND]: Verification link requested");
    }

    @Test
    void doesNotResendLoginLinkWithoutPendingLogin() throws Exception {
        createUser(true, UserStatus.ACTIVE);

        resend("jdoe@example.com", "login")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertThat(hostRepository.count()).isOne();
        assertSingleEvent(EventLogSeverity.MEDIUM, "[RESEND FAILED]: no pending verification");
    }

    @Test
    void consumingLoginTokenRemovesPendingVerification() throws Exception {
        createUser(true, UserStatus.ACTIVE);
        login();
        String token = singleToken();

        mockMvc.perform(clientRequest("/auth/mfa/confirm/login/" + token))
                .andExpect(status().isOk());

        resend("jdoe@example.com", "login")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(redis.keys(PENDING_PREFIX + "*")).isEmpty();
    }

    @Test
    void resendsUnlockLinkForLockedAccount() throws Exception {
        JUser user = createUser(true, UserStatus.LOCKED);

        resend("jdoe@example.com", "unlock-account")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(UNLOCK_MESSAGE));

        String token = singleToken();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("UNLOCK_ACCOUNT:" + user.getId());
        assertThat(redis.opsForValue().get(PENDING_PREFIX + "UNLOCK_ACCOUNT:" + user.getId()))
                .isEqualTo(token);

        assertThat(latestEmail())
                .contains(
                        "jdoe@example.com",
                        "Unlock your account",
                        "http://localhost:5173/verify/unlock-account/" + token);

        assertThat(hostRepository.count()).isOne();
        assertSingleEvent(EventLogSeverity.INFO, "[RESEND]: Verification link requested");
    }

    @Test
    void doesNotResendUnlockLinkForActiveAccount() throws Exception {
        createUser(true, UserStatus.ACTIVE);

        resend("jdoe@example.com", "unlock-account")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertThat(hostRepository.count()).isOne();
        assertSingleEvent(EventLogSeverity.MEDIUM, "[RESEND FAILED]: no pending verification");
    }

    @Test
    void resendsChangeEmailLinkToPendingNewAddress() throws Exception {
        JUser user = createUser(true, UserStatus.ACTIVE);
        String previousToken =
                verificationTokenService.createForEmailChange(user.getId(), "jdoe.new@example.com");

        resend("jdoe@example.com", "change-email")
                .andExpect(status().isAccepted())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "A verification link has been sent to your new email address"));

        String token = singleToken();
        assertThat(token).isNotEqualTo(previousToken);
        assertThat(redis.hasKey(NEW_EMAIL_PREFIX + previousToken)).isFalse();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("CHANGE_EMAIL:" + user.getId());
        assertThat(redis.opsForValue().get(NEW_EMAIL_PREFIX + token))
                .isEqualTo("jdoe.new@example.com");

        assertThat(latestEmail())
                .contains(
                        "\"Address\":\"jdoe.new@example.com\"",
                        "Confirm your new email address",
                        "http://localhost:5173/verify/change-email/" + token);
        assertSingleEvent(EventLogSeverity.INFO, "[RESEND]: Verification link requested");
    }

    @Test
    void doesNotResendChangeEmailLinkWithoutPendingChange() throws Exception {
        createUser(true, UserStatus.ACTIVE);

        resend("jdoe@example.com", "change-email")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertSingleEvent(EventLogSeverity.MEDIUM, "[RESEND FAILED]: no pending verification");
    }

    @Test
    void changePasswordHasNoPendingVerification() throws Exception {
        createUser(true, UserStatus.ACTIVE);

        resend("jdoe@example.com", "change-password")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NO_PENDING));

        assertNoVerificationSent();
        assertThat(hostRepository.count()).isOne();
        assertSingleEvent(EventLogSeverity.MEDIUM, "[RESEND FAILED]: no pending verification");
    }

    @Test
    void emailIsNormalizedBeforeLookup() throws Exception {
        createUser(false, UserStatus.ACTIVE);

        resend("  JDoe@Example.com  ", null).andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
    }

    @Test
    void unknownFlowIsUnprocessable() throws Exception {
        createUser(false, UserStatus.ACTIVE);

        resend("jdoe@example.com", "register")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Unknown flow value"));

        assertNoVerificationSent();
    }

    @Test
    void typeIsTrimmedAndCaseInsensitive() throws Exception {
        JUser user = createUser(true, UserStatus.ACTIVE);
        login();

        resend("jdoe@example.com", "  LoGiN  ")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(EMAIL_MESSAGE));

        String token = redis.opsForValue().get(PENDING_PREFIX + "LOGIN:" + user.getId());
        assertThat(token).isNotNull();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("LOGIN:" + user.getId());
    }

    @Test
    void blankTypeDefaultsToRegistration() throws Exception {
        JUser user = createUser(false, UserStatus.ACTIVE);

        for (String type : new String[] {"", "   "}) {
            resend("jdoe@example.com", type)
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.message").value(EMAIL_MESSAGE));
        }

        String token = singleToken();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("REGISTER:" + user.getId());
        assertThat(redis.opsForValue().get(PENDING_PREFIX + "REGISTER:" + user.getId()))
                .isEqualTo(token);
    }

    @Test
    void missingEmailIsUnprocessable() throws Exception {
        assertUnprocessable(null, "email is required and cannot be blank");
    }

    @Test
    void blankEmailIsUnprocessable() throws Exception {
        assertUnprocessable("   ", "email is required and cannot be blank");
    }

    @Test
    void tooLongEmailIsUnprocessable() throws Exception {
        assertUnprocessable(
                "a".repeat(89) + "@example.com", "email must not exceed 100 characters");
    }

    @Test
    void invalidEmailIsUnprocessable() throws Exception {
        assertUnprocessable("not-an-email", "Email not-an-email is not valid");
    }

    @Test
    void textOnlyClientIsNotAcceptableBeforeAnythingIsSent() throws Exception {
        createUser(false, UserStatus.ACTIVE);

        mockMvc.perform(
                        post("/auth/resend-link")
                                .param("email", "jdoe@example.com")
                                .accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNoVerificationSent();
        assertNothingRecorded();
    }

    @Test
    void getIsMethodNotAllowed() throws Exception {
        mockMvc.perform(get("/auth/resend-link"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.message").value("Method not allowed."));

        assertNothingRecorded();
    }

    @Test
    void trailingSlashIsDeniedBeforeMvc() throws Exception {
        mockMvc.perform(clientRequest("/auth/resend-link/").param("email", "jdoe@example.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    @Test
    void failedEmailLeavesNoToken() throws Exception {
        JUser user = createUser(false, UserStatus.ACTIVE);
        doThrow(new MailSendException("SMTP unavailable")).when(emailService).sendMail(any());

        resend("jdoe@example.com", null).andExpect(status().isInternalServerError());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(redis.keys(PENDING_PREFIX + "*")).isEmpty();
        assertThat(verificationTokenService.hasPending(user.getId(), VerificationFlow.REGISTER))
                .isFalse();
        assertNothingRecorded();
    }

    @Test
    void bannedHostIsForbiddenAndLogged() throws Exception {
        JUser user = createUser(false, UserStatus.ACTIVE);
        JHost bannedHost =
                hostRepository.saveAndFlush(
                        JHost.builder()
                                .user(user)
                                .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                                .status(HostStatus.BANNED)
                                .build());

        resend("jdoe@example.com", null)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());

        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(bannedHost.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo("[RESEND FAILED]: host banned");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    private void assertUnprocessable(String email, String message) throws Exception {
        resend(email, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(message));

        assertNoVerificationSent();
        assertNothingRecorded();
    }

    private void assertNoVerificationSent() {
        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(redis.keys(PENDING_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    private void assertSingleEvent(EventLogSeverity severity, String description) {
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(severity);
        assertThat(event.getDescription()).isEqualTo(description);
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    private void assertEvent(EventLogSeverity severity, String description) {
        assertThat(eventLogRepository.findAll())
                .anySatisfy(event -> {
                    assertThat(event.getSeverity()).isEqualTo(severity);
                    assertThat(event.getDescription()).isEqualTo(description);
                    assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
                });
    }

    private String singleToken() {
        return redis.keys(TOKEN_PREFIX + "*").iterator().next().substring(TOKEN_PREFIX.length());
    }

    private JUser createUser(boolean verified, UserStatus status) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username("jdoe")
                        .password(passwordEncoder.encode(PASSWORD))
                        .firstName("John")
                        .lastName("Doe")
                        .email("jdoe@example.com")
                        .verified(verified)
                        .status(status)
                        .build());
    }

    private void login() throws Exception {
        mockMvc.perform(
                        clientRequest("/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"email":"jdoe@example.com","password":"%s"}\
                                        """
                                                .formatted(PASSWORD)))
                .andExpect(status().isAccepted());
    }

    private ResultActions resend(String email, String type) throws Exception {
        var request = clientRequest("/auth/resend-link");
        if (email != null) {
            request.param("email", email);
        }
        if (type != null) {
            request.param("type", type);
        }
        return mockMvc.perform(request);
    }

    private MockHttpServletRequestBuilder clientRequest(String url) {
        return post(url).header(HttpHeaders.USER_AGENT, USER_AGENT).with(FROM_CLIENT);
    }

    private static String latestEmail() {
        return RestClient.create(mailpitApiUrl())
                .get()
                .uri("/message/latest")
                .retrieve()
                .body(String.class);
    }
}
