package com.techindna.relay.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.techindna.relay.service.enums.VerificationFlow;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class AuthConfirmUnlockTest extends TestcontainersConfig {

    private static final String TOKEN_PREFIX = "auth:verification:";
    private static final String CLIENT_IP = "198.51.100.7";
    private static final String USER_AGENT = "AuthConfirmUnlockTest";
    private static final String INVALID_TOKEN = "Invalid or expired token";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private StringRedisTemplate redis;

    @Autowired private VerificationTokenService verificationTokenService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
        redis.delete(redis.keys(TOKEN_PREFIX + "*"));
    }

    @Test
    void unlocksLockedAccountAndConsumesToken() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        confirm(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Account unlocked successfully"));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.ACTIVE);
        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(user, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription()).isEqualTo("[UNLOCK]: Account unlocked");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void unlockResetsFailedLoginAttempts() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        redis.opsForValue().set("auth:login:attempts:" + user.getId(), "5");
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        confirm(token).andExpect(status().isOk());

        assertThat(redis.hasKey("auth:login:attempts:" + user.getId())).isFalse();
    }

    @Test
    void replayedTokenIsUnauthorized() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        confirm(token).andExpect(status().isOk());

        assertUnauthorized(token);
    }

    @Test
    void unknownTokenIsUnauthorized() throws Exception {
        assertUnauthorized(UUID.randomUUID().toString());
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void loginTokenIsUnauthorizedAndDoesNotUnlock() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        String token = verificationTokenService.createForUser(user.getId(), VerificationFlow.LOGIN);

        assertUnauthorized(token);

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.LOCKED);
    }

    @Test
    void tokenOfDeletedUserIsUnauthorized() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);
        userRepository.deleteAll();

        assertUnauthorized(token);
        assertThat(hostRepository.count()).isZero();
    }

    @Test
    void accountNoLongerLockedIsForbiddenAndLogged() throws Exception {
        JUser user = createUser(UserStatus.INACTIVE);
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        confirm(token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account not locked"));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.INACTIVE);
        assertBlockedEvent("account not locked");
    }

    @Test
    void bannedHostIsForbiddenAndAccountStaysLocked() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        confirm(token)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertThat(redis.keys(TOKEN_PREFIX + "*")).isEmpty();
        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.LOCKED);
        assertBlockedEvent("host banned");
    }

    @Test
    void onlyPostIsPublic() throws Exception {
        mockMvc.perform(get("/auth/mfa/confirm/unlock/{token}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void textOnlyClientIsNotAcceptableAndTokenIsKept() throws Exception {
        JUser user = createUser(UserStatus.LOCKED);
        String token =
                verificationTokenService.createForUser(
                        user.getId(), VerificationFlow.UNLOCK_ACCOUNT);

        mockMvc.perform(
                        post("/auth/mfa/confirm/unlock/{token}", token)
                                .accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable());

        assertThat(redis.keys(TOKEN_PREFIX + "*")).hasSize(1);
        assertThat(userRepository.findById(user.getId()).orElseThrow().getStatus())
                .isEqualTo(UserStatus.LOCKED);
    }

    private void assertUnauthorized(String token) throws Exception {
        confirm(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(INVALID_TOKEN));
    }

    private void assertBlockedEvent(String reason) {
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo("[UNLOCK FAILED]: " + reason);
    }

    private ResultActions confirm(String token) throws Exception {
        return mockMvc.perform(
                post("/auth/mfa/confirm/unlock/{token}", token)
                        .with(request -> {
                            request.setRemoteAddr(CLIENT_IP);
                            return request;
                        })
                        .header(HttpHeaders.USER_AGENT, USER_AGENT)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED));
    }

    private JUser createUser(UserStatus status) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username("jdoe")
                        .password("hash")
                        .firstName("John")
                        .lastName("Doe")
                        .email("jdoe@example.com")
                        .verified(true)
                        .status(status)
                        .build());
    }
}
