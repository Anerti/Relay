package com.techindna.relay.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.techindna.relay.service.mail.EmailService;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;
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
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class AuthChangeEmailTest extends TestcontainersConfig {

    private static final String TOKEN_PREFIX = "auth:verification:";
    private static final String PENDING_PREFIX = "auth:pending:";
    private static final String NEW_EMAIL_PREFIX = "auth:new-email:";
    private static final String CLIENT_IP = "203.0.113.42";
    private static final String USER_AGENT = "AuthChangeEmailTest";
    private static final String PASSWORD = "StrongPassword1!";
    private static final String EMAIL = "jdoe@example.com";
    private static final String NEW_EMAIL = "jdoe.new@example.com";
    private static final String INVALID_CREDENTIALS = "Invalid credentials";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private StringRedisTemplate redis;

    @MockitoSpyBean private EmailService emailService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
        redis.delete(redis.keys("auth:*"));
    }

    @Test
    void requestsChangeAndEmailsLinkToNewAddress() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of()), tokenFor(user))
                .andExpect(status().isAccepted())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "A verification link has been sent to your new email address"));

        String token = singleToken();
        assertThat(redis.opsForValue().get(TOKEN_PREFIX + token))
                .isEqualTo("CHANGE_EMAIL:" + user.getId());
        assertThat(redis.opsForValue().get(NEW_EMAIL_PREFIX + token)).isEqualTo(NEW_EMAIL);
        assertThat(redis.opsForValue().get(PENDING_PREFIX + "CHANGE_EMAIL:" + user.getId()))
                .isEqualTo(token);
        assertThat(redis.getExpire(NEW_EMAIL_PREFIX + token, TimeUnit.SECONDS))
                .isPositive()
                .isLessThanOrEqualTo(900);
        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);

        assertThat(latestRecipient()).isEqualTo(NEW_EMAIL);
        assertThat(latestEmail())
                .contains(
                        "Confirm your new email address",
                        "switch your account to this address",
                        "http://localhost:5173/verify/change-email/" + token,
                        CLIENT_IP,
                        "Lisbon",
                        USER_AGENT);

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription()).isEqualTo("[EMAIL]: Change requested");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void newEmailIsNormalized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of("newEmail", "  JDoe.New@Example.com  ")), tokenFor(user))
                .andExpect(status().isAccepted());

        assertThat(redis.opsForValue().get(NEW_EMAIL_PREFIX + singleToken())).isEqualTo(NEW_EMAIL);
        assertThat(latestRecipient()).isEqualTo(NEW_EMAIL);
    }

    @Test
    void secondRequestRevokesFirstLink() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        changeEmail(body(Map.of()), tokenFor(user)).andExpect(status().isAccepted());
        String first = singleToken();

        changeEmail(body(Map.of("newEmail", "other@example.com")), tokenFor(user))
                .andExpect(status().isAccepted());

        String second = singleToken();
        assertThat(second).isNotEqualTo(first);
        assertThat(redis.hasKey(NEW_EMAIL_PREFIX + first)).isFalse();
        assertThat(redis.opsForValue().get(NEW_EMAIL_PREFIX + second))
                .isEqualTo("other@example.com");
    }

    @Test
    void existingHostIsReused() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        JHost host = createHost(user, HostStatus.AUTHORIZED);

        changeEmail(body(Map.of()), tokenFor(user)).andExpect(status().isAccepted());

        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.findAll().getFirst().getHost().getId())
                .isEqualTo(host.getId());
    }

    @Test
    void failedEmailLeavesNoTokenAndRecordsNothing() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        doThrow(new MailSendException("SMTP unavailable")).when(emailService).sendMail(any());

        changeEmail(body(Map.of()), tokenFor(user)).andExpect(status().isInternalServerError());

        assertThat(redis.keys("auth:*")).isEmpty();
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
        assertThat(reload(user).getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void inactiveAccountCanRequestChange() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.INACTIVE);

        changeEmail(body(Map.of()), tokenFor(user)).andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
    }

    @Test
    void tokenWithoutRoleRequestsChange() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(
                        body(Map.of()),
                        jwtTokenProvider.generateToken(user.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
    }

    @Test
    void wrongPasswordIsUnauthorizedAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of("password", "WrongPassword1!")), tokenFor(user))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(INVALID_CREDENTIALS));

        assertBlockedEventLogged(user, "[EMAIL]: Operation failed due to invalid credentials");
    }

    @Test
    void lockedAccountIsForbiddenAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.LOCKED);

        changeEmail(body(Map.of()), tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "This account is locked and cannot change its email address."));

        assertBlockedEventLogged(user, "[EMAIL]: Operation failed due to locked account");
    }

    @Test
    void unverifiedAccountIsForbiddenAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, false, UserStatus.ACTIVE);

        changeEmail(body(Map.of()), tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account has not been verified"));

        assertBlockedEventLogged(user, "[EMAIL]: Operation failed due to unverified account");
    }

    @Test
    void bannedHostIsForbiddenAndLogged() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        createHost(user, HostStatus.BANNED);

        changeEmail(body(Map.of()), tokenFor(user))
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
    void deletedAccountIsUnauthorized() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        String token = tokenFor(user);
        userRepository.delete(user);

        changeEmail(body(Map.of()), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(INVALID_CREDENTIALS));

        assertNothingRecorded();
    }

    @Test
    void currentEmailIsUnprocessable() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of("newEmail", " JDoe@Example.com ")), tokenFor(user))
                .andExpect(status().isUnprocessableContent())
                .andExpect(
                        jsonPath("$.message")
                                .value("New email must differ from the current email"));

        assertNothingRecorded();
    }

    @Test
    void emailOfAnotherAccountIsConflict() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);
        createUser("other", NEW_EMAIL, false, UserStatus.ACTIVE);

        changeEmail(body(Map.of("newEmail", "JDoe.New@example.com")), tokenFor(user))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cannot use this email"));

        assertNothingRecorded();
    }

    @Test
    void blankNewEmailIsUnprocessable() throws Exception {
        assertUnprocessable("newEmail", "  ", "newEmail is required and cannot be blank");
    }

    @Test
    void tooLongNewEmailIsUnprocessable() throws Exception {
        assertUnprocessable(
                "newEmail",
                "a".repeat(89) + "@example.com",
                "newEmail must not exceed 100 characters");
    }

    @Test
    void invalidNewEmailIsUnprocessable() throws Exception {
        assertUnprocessable("newEmail", "not-an-email", "Email not-an-email is not valid");
    }

    @Test
    void blankPasswordIsUnprocessable() throws Exception {
        assertUnprocessable("password", "", "password is required and cannot be blank");
    }

    @Test
    void tooLongPasswordIsUnprocessable() throws Exception {
        assertUnprocessable(
                "password", PASSWORD + "a".repeat(240), "password must not exceed 255 characters");
    }

    @Test
    void missingBodyIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        perform(post("/auth/change-email").contentType(MediaType.APPLICATION_JSON), tokenFor(user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed."));

        assertNothingRecorded();
    }

    @Test
    void wrongContentTypeIsUnsupported() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        perform(
                        post("/auth/change-email")
                                .contentType(MediaType.TEXT_PLAIN)
                                .content(body(Map.of())),
                        tokenFor(user))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("Unsupported content type."));

        assertNothingRecorded();
    }

    @Test
    void acceptWithoutJsonIsNotAcceptableAndSendsNothing() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        perform(
                        post("/auth/change-email")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_PLAIN)
                                .content(body(Map.of())),
                        tokenFor(user))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingRecorded();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of()), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    @Test
    void invalidTokenIsUnauthorized() throws Exception {
        createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of()), "not-a-jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(
                        body(Map.of()),
                        jwtTokenProvider.generateToken(
                                user.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        perform(get("/auth/change-email"), tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));
    }

    private void assertUnprocessable(String field, String value, String message) throws Exception {
        JUser user = createUser("jdoe", EMAIL, true, UserStatus.ACTIVE);

        changeEmail(body(Map.of(field, value)), tokenFor(user))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(message));

        assertNothingRecorded();
    }

    private void assertBlockedEventLogged(JUser user, String description) {
        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
        assertThat(redis.keys("auth:*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
        assertThat(redis.keys("auth:*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    private String singleToken() {
        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
        return redis.keys(TOKEN_PREFIX + "*").iterator().next().substring(TOKEN_PREFIX.length());
    }

    private JUser createUser(String username, String email, boolean verified, UserStatus status) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username(username)
                        .password(passwordEncoder.encode(PASSWORD))
                        .firstName("John")
                        .lastName("Doe")
                        .email(email)
                        .verified(verified)
                        .status(status)
                        .build());
    }

    private JHost createHost(JUser user, HostStatus status) {
        return hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(status)
                        .build());
    }

    private JUser reload(JUser user) {
        return userRepository.findById(user.getId()).orElseThrow();
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private static String body(Map<String, String> changes) {
        Map<String, String> fields =
                new HashMap<>(Map.of("newEmail", NEW_EMAIL, "password", PASSWORD));
        fields.putAll(changes);
        return new ObjectMapper().writeValueAsString(fields);
    }

    private ResultActions changeEmail(String body, String token) throws Exception {
        return perform(
                post("/auth/change-email").contentType(MediaType.APPLICATION_JSON).content(body),
                token);
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder, String token)
            throws Exception {
        return mockMvc.perform(
                builder.header(HttpHeaders.USER_AGENT, USER_AGENT)
                        .with(request -> {
                            request.setRemoteAddr(CLIENT_IP);
                            if (token != null) {
                                request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                            }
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
