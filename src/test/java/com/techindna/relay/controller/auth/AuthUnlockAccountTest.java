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
import com.techindna.relay.controller.dto.UnlockAccountInput;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.mail.EmailService;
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
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class AuthUnlockAccountTest extends TestcontainersConfig {

    private static final String TOKEN_PREFIX = "auth:verification:";
    private static final String PASSWORD = "StrongPassword1!";
    private static final String CLIENT_IP = "203.0.113.42";
    private static final String UNKNOWN_GEOIP_IP = "198.51.100.7";
    private static final String USER_AGENT = "AuthUnlockAccountTest";
    private static final String ACCOUNT_NOT_LOCKED = "Account not locked";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private StringRedisTemplate redis;

    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoSpyBean private EmailService emailService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
        redis.delete(redis.keys(TOKEN_PREFIX + "*"));
    }

    @Test
    void sendsUnlockLinkForLockedAccount() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);

        unlock("jdoe@example.com", CLIENT_IP)
                .andExpect(status().isAccepted())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "A verification link has been sent to your email to unlock your account"));

        String key = redis.keys(TOKEN_PREFIX + "*").iterator().next();
        assertThat(redis.opsForValue().get(key)).isEqualTo("UNLOCK_ACCOUNT:" + user.getId());
        assertThat(redis.getExpire(key, TimeUnit.SECONDS)).isPositive().isLessThanOrEqualTo(900);

        String token = key.substring(TOKEN_PREFIX.length());
        assertThat(latestEmail())
                .contains(
                        "jdoe@example.com",
                        "Unlock your account",
                        "This link expires in",
                        "15 minutes",
                        "http://localhost:5173/verify/unlock-account/" + token,
                        CLIENT_IP,
                        "Europe",
                        "Portugal",
                        "Lisbon",
                        "Europe/Lisbon",
                        "38.7167",
                        "-9.1333",
                        "20 km",
                        "MEO - SERVICOS DE COMUNICACOES E MULTIMEDIA S.A.",
                        USER_AGENT)
                .doesNotContain("N/A")
                .containsPattern("Requested At\\s+\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(host.getLastSeenAt()).isNotNull();

        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription()).isEqualTo("[UNLOCK]: Verification link requested");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void emailIsNormalizedBeforeLookup() throws Exception {
        createUser(UserStatus.LOCKED);

        unlock("  JDoe@Example.com  ", CLIENT_IP).andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
    }

    @Test
    void unknownEmailIsForbiddenAndRevealsNothing() throws Exception {
        unlock("unknown@example.com", CLIENT_IP)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ACCOUNT_NOT_LOCKED));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void activeAccountIsForbiddenAndLogged() throws Exception {
        createUser(UserStatus.ACTIVE);

        unlock("jdoe@example.com", CLIENT_IP)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ACCOUNT_NOT_LOCKED));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
        assertAccountNotLockedEvent();
    }

    @Test
    void inactiveAccountIsForbiddenAndLogged() throws Exception {
        createUser(UserStatus.INACTIVE);

        unlock("jdoe@example.com", CLIENT_IP)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ACCOUNT_NOT_LOCKED));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
        assertAccountNotLockedEvent();
    }

    @Test
    void unverifiedLockedAccountCanStillRequestUnlock() throws Exception {
        createUser(UserStatus.LOCKED, false);

        unlock("jdoe@example.com", CLIENT_IP).andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
        assertThat(eventLogRepository.findAll().getFirst().getDescription())
                .isEqualTo("[UNLOCK]: Verification link requested");
    }

    @Test
    void bannedHostIsForbiddenAndLogged() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        JHost bannedHost =
                hostRepository.saveAndFlush(
                        JHost.builder()
                                .user(user)
                                .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                                .status(HostStatus.BANNED)
                                .build());

        unlock("jdoe@example.com", CLIENT_IP)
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
        assertThat(event.getDescription()).isEqualTo("[UNLOCK FAILED]: host banned");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void bannedHostIsCheckedBeforeAccountStatus() throws Exception {
        JUser user = createUser(UserStatus.ACTIVE);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());

        unlock("jdoe@example.com", CLIENT_IP)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
        assertThat(eventLogRepository.findAll().getFirst().getDescription())
                .isEqualTo("[UNLOCK FAILED]: host banned");
    }

    @Test
    void anotherHostCanStillRequestUnlockWhenOneIsBanned() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());

        unlock("jdoe@example.com", UNKNOWN_GEOIP_IP).andExpect(status().isAccepted());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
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
        createUser(UserStatus.LOCKED);

        mockMvc.perform(
                        post("/auth/unlock")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\": \"jdoe@example.com\"}")
                                .accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    @Test
    void missingBodyIsBadRequest() throws Exception {
        mockMvc.perform(post("/auth/unlock").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed."));

        verify(emailService, never()).sendMail(any());
    }

    @Test
    void queryParameterIsNotAccepted() throws Exception {
        createUser(UserStatus.LOCKED);

        mockMvc.perform(post("/auth/unlock").param("email", "jdoe@example.com"))
                .andExpect(status().isBadRequest());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    @Test
    void getIsMethodNotAllowed() throws Exception {
        mockMvc.perform(get("/auth/unlock"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.message").value("Method not allowed."));
    }

    @Test
    void failedEmailDeletesTokenAndFailsTheRequest() throws Exception {
        createUser(UserStatus.LOCKED);
        doThrow(new MailSendException("SMTP unavailable")).when(emailService).sendMail(any());

        unlock("jdoe@example.com", CLIENT_IP)
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Something went wrong, please try again later"));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    private void assertAccountNotLockedEvent() {
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo("[UNLOCK FAILED]: account not locked");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    private void assertUnprocessable(String email, String message) throws Exception {
        unlock(email)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(message));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        verify(emailService, never()).sendMail(any());
    }

    private JUser createUser(UserStatus status) {
        return createUser(status, true);
    }

    private JUser createUser(UserStatus status, boolean verified) {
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

    private ResultActions unlock(String email) throws Exception {
        return unlock(email, CLIENT_IP);
    }

    private ResultActions unlock(String email, String ipAddress) throws Exception {
        MockHttpServletRequestBuilder request =
                post("/auth/unlock")
                        .with(builder -> {
                            builder.setRemoteAddr(ipAddress);
                            return builder;
                        })
                        .header(HttpHeaders.USER_AGENT, USER_AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UnlockAccountInput(email)));
        return mockMvc.perform(request);
    }

    private static String latestEmail() {
        return RestClient.create(mailpitApiUrl())
                .get()
                .uri("/message/latest")
                .retrieve()
                .body(String.class);
    }
}
