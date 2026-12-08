package com.techindna.relay.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import com.techindna.relay.security.jwt.JwtTokenProvider;
import com.techindna.relay.service.enums.VerificationFlow;
import com.techindna.relay.service.mail.EmailService;
import com.techindna.relay.service.redis.VerificationTokenService;
import java.net.InetAddress;
import java.util.UUID;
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
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class AuthConfirmEmailChangeTest extends TestcontainersConfig {

    private static final String TOKEN_PREFIX = "auth:verification:";
    private static final String CLIENT_IP = "203.0.113.42";
    private static final String USER_AGENT = "AuthConfirmEmailChangeTest";
    private static final String PASSWORD = "StrongPassword1!";
    private static final String EMAIL = "jdoe@example.com";
    private static final String NEW_EMAIL = "jdoe.new@example.com";
    private static final String INVALID_TOKEN = "Invalid or expired token";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private StringRedisTemplate redis;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @Autowired private VerificationTokenService verificationTokenService;

    @MockitoSpyBean private EmailService emailService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
        redis.delete(redis.keys("auth:*"));
    }

    @Test
    void changesEmailAndNotifiesOldAddress() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);

        confirm(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Email address changed successfully"));

        JUser updated = reload(user);
        assertThat(updated.getEmail()).isEqualTo(NEW_EMAIL);
        assertThat(updated.getVerified()).isTrue();
        assertThat(redis.keys("auth:*")).isEmpty();

        assertThat(latestRecipient()).isEqualTo(EMAIL);
        assertThat(latestEmail())
                .contains(
                        "Your email address was changed",
                        "The email address of your account was changed.",
                        NEW_EMAIL,
                        CLIENT_IP,
                        "Lisbon",
                        USER_AGENT,
                        "If you did not change your email address, contact support immediately.");

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription()).isEqualTo("[EMAIL]: Email address changed");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void requestedChangeIsConfirmedThroughTheEmailedLink() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        perform(
                        post("/auth/change-email")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer "
                                                + jwtTokenProvider.generateToken(
                                                        user.getId().toString(),
                                                        user.getRole().name(),
                                                        CLIENT_IP))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"newEmail":"%s","password":"%s"}\
                                        """
                                                .formatted(NEW_EMAIL, PASSWORD)))
                .andExpect(status().isAccepted());
        String token =
                redis.keys(TOKEN_PREFIX + "*").iterator().next().substring(TOKEN_PREFIX.length());

        mockMvc.perform(get("/auth/verify/{token}", token).accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "<form method=\"post\" action=\"/auth/mfa/confirm/change-email/"
                                                        + token
                                                        + "\">")));

        confirm(token).andExpect(status().isOk());

        assertThat(reload(user).getEmail()).isEqualTo(NEW_EMAIL);
        perform(
                        post("/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"email":"%s","password":"%s"}\
                                        """
                                                .formatted(NEW_EMAIL, PASSWORD)))
                .andExpect(status().isAccepted());
    }

    @Test
    void inactiveAccountCanConfirm() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.INACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);

        confirm(token).andExpect(status().isOk());

        assertThat(reload(user).getEmail()).isEqualTo(NEW_EMAIL);
    }

    @Test
    void replayedTokenIsUnauthorized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);
        confirm(token).andExpect(status().isOk());

        assertUnauthorized(token);
    }

    @Test
    void unknownTokenIsUnauthorized() throws Exception {
        assertUnauthorized(UUID.randomUUID().toString());

        assertNothingRecorded();
    }

    @Test
    void supersededTokenIsUnauthorized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String first = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);
        String second =
                verificationTokenService.createForEmailChange(user.getId(), "other@example.com");

        assertUnauthorized(first);
        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);

        confirm(second).andExpect(status().isOk());
        assertThat(reload(user).getEmail()).isEqualTo("other@example.com");
    }

    @Test
    void loginTokenIsUnauthorizedAndChangesNothing() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForUser(user.getId(), VerificationFlow.LOGIN);

        assertUnauthorized(token);

        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertNothingRecorded();
    }

    @Test
    void tokenWithoutNewEmailIsUnauthorized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token =
                verificationTokenService.createForUser(user.getId(), VerificationFlow.CHANGE_EMAIL);

        assertUnauthorized(token);

        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertNothingRecorded();
    }

    @Test
    void tokenOfDeletedUserIsUnauthorized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);
        userRepository.deleteAll();

        assertUnauthorized(token);

        assertNothingRecorded();
    }

    @Test
    void lockedAccountIsForbiddenAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.LOCKED);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);

        confirm(token)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "This account is locked and cannot change its email address."));

        assertBlockedEventLogged(user, "[EMAIL]: Operation failed due to locked account");
    }

    @Test
    void bannedHostIsForbiddenAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);

        confirm(token)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertBlockedEventLogged(user, "[EMAIL]: Operation failed due to banned host");
    }

    @Test
    void emailTakenSinceTheRequestIsConflict() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);
        createUser("other", NEW_EMAIL, UserStatus.ACTIVE);

        confirm(token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This email address is already in use"));

        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertThat(redis.keys("auth:*")).isEmpty();
        assertNothingRecorded();
    }

    @Test
    void failedNotificationRollsBackEmailChange() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);
        doThrow(new MailSendException("SMTP unavailable")).when(emailService).sendMail(any());

        confirm(token)
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to send email-change notification email"));

        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void onlyPostIsPublic() throws Exception {
        mockMvc.perform(get("/auth/mfa/confirm/change-email/{token}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void textOnlyClientIsNotAcceptableAndTokenIsKept() throws Exception {
        JUser user = createUser("jdoe", EMAIL, UserStatus.ACTIVE);
        String token = verificationTokenService.createForEmailChange(user.getId(), NEW_EMAIL);

        perform(post("/auth/mfa/confirm/change-email/{token}", token).accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertNothingRecorded();
    }

    private void assertUnauthorized(String token) throws Exception {
        confirm(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(INVALID_TOKEN));
    }

    private void assertBlockedEventLogged(JUser user, String description) {
        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
        assertThat(redis.keys("auth:*")).isEmpty();
        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
        verify(emailService, never()).sendMail(any());
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
        verify(emailService, never()).sendMail(any());
    }

    private JUser createUser(String username, String email, UserStatus status) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username(username)
                        .password(passwordEncoder.encode(PASSWORD))
                        .firstName("John")
                        .lastName("Doe")
                        .email(email)
                        .verified(true)
                        .status(status)
                        .build());
    }

    private JUser reload(JUser user) {
        return userRepository.findById(user.getId()).orElseThrow();
    }

    private ResultActions confirm(String token) throws Exception {
        return perform(
                post("/auth/mfa/confirm/change-email/{token}", token)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED));
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(
                builder.header(HttpHeaders.USER_AGENT, USER_AGENT)
                        .with(request -> {
                            request.setRemoteAddr(CLIENT_IP);
                            return request;
                        }));
    }

    private static String latestEmail() {
        return RestClient.create(mailpitApiUrl())
                .get()
                .uri("/message/latest")
                .retrieve()
                .body(String.class);
    }

    private static String latestRecipient() {
        JsonNode message = new ObjectMapper().readTree(latestEmail());
        return message.get("To").get(0).get("Address").asString();
    }
}
