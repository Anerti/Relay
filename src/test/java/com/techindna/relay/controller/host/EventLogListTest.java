package com.techindna.relay.controller.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.jwt.JwtTokenProvider;
import java.net.InetAddress;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class EventLogListTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String HOST_IP = "198.51.100.1";
    private static final String USER_AGENT = "EventLogListTest/1.0";
    private static final String READ_EVENT = "[HOST]: Event logs read for " + HOST_IP;
    private static final String FORBIDDEN = "Cannot access this resource.";
    private static final Instant LAST_SEEN =
            Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void guestListsOwnHostLogsNewestFirst() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog older = createEvent(host, EventLogSeverity.INFO, "[LOGIN]: Account signed in");
        JEventLog newer =
                createEvent(host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: invalid credentials");
        JEventLog stored = eventLogRepository.findById(newer.getId()).orElseThrow();

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())))
                .andExpect(jsonPath("$.data[0].hostId").value(host.getId().toString()))
                .andExpect(jsonPath("$.data[0].userAgent").value("Seeded/1.0"))
                .andExpect(jsonPath("$.data[0].severity").value("medium"))
                .andExpect(
                        jsonPath("$.data[0].description")
                                .value("[LOGIN FAILED]: invalid credentials"))
                .andExpect(jsonPath("$.data[0].createdAt").value(stored.getCreatedAt().toString()))
                .andExpect(jsonPath("$.meta.page").value(1))
                .andExpect(jsonPath("$.meta.size").value(10))
                .andExpect(jsonPath("$.meta.total").value(2));

        assertReadEventOnCallerHost(user, 3);
    }

    @Test
    void listsOnlyTheHostsLogs() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("jane", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog own = createEvent(host, EventLogSeverity.INFO, "Own");
        createEvent(createHost(user, "198.51.100.2"), EventLogSeverity.INFO, "Other host");
        createEvent(createHost(other, HOST_IP), EventLogSeverity.INFO, "Other account");

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(own.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void readingTheCurrentHostLogsExcludesTheReadEvent() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, CLIENT_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "[LOGIN]: Account signed in");

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));

        assertThat(hostRepository.count()).isEqualTo(1);
        assertThat(hostRepository.findById(host.getId()).orElseThrow().getLastSeenAt())
                .isAfter(LAST_SEEN);
        assertThat(eventLogRepository.findAll())
                .filteredOn(log ->
                        ("[HOST]: Event logs read for " + CLIENT_IP).equals(log.getDescription()))
                .singleElement()
                .satisfies(log -> assertThat(log.getHost().getId()).isEqualTo(host.getId()));
    }

    @Test
    void superuserListsGuestHostLogs() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(guest, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Guest event");

        listLogs(guest.getId().toString(), host.getId().toString(), "", superuser)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())));

        assertReadEventOnCallerHost(superuser, 2);
    }

    @Test
    void superuserListsOwnHostLogs() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JHost host = createHost(superuser, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Own event");

        listLogs(superuser.getId().toString(), host.getId().toString(), "", superuser)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())));

        assertReadEventOnCallerHost(superuser, 2);
    }

    @Test
    void noLogsReturnsNullData() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.meta.total").value(0));

        assertReadEventOnCallerHost(user, 1);
    }

    @Test
    void paginatesResults() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        createEvent(host, EventLogSeverity.INFO, "First");
        JEventLog middle = createEvent(host, EventLogSeverity.INFO, "Second");
        createEvent(host, EventLogSeverity.INFO, "Third");

        listLogs(user.getId().toString(), host.getId().toString(), "?page=2&size=1", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.meta.page").value(2))
                .andExpect(jsonPath("$.meta.size").value(1))
                .andExpect(jsonPath("$.meta.total").value(3));
    }

    @Test
    void orderAscListsOldestFirst() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog older = createEvent(host, EventLogSeverity.INFO, "Older");
        JEventLog newer = createEvent(host, EventLogSeverity.INFO, "Newer");

        listLogs(user.getId().toString(), host.getId().toString(), "?order=asc", user)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                older.getId().toString(),
                                                newer.getId().toString())));
    }

    @Test
    void unknownOrderListsNewestFirst() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog older = createEvent(host, EventLogSeverity.INFO, "Older");
        JEventLog newer = createEvent(host, EventLogSeverity.INFO, "Newer");

        listLogs(user.getId().toString(), host.getId().toString(), "?order=sideways", user)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())));
    }

    @Test
    void upperCaseAscListsOldestFirst() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog older = createEvent(host, EventLogSeverity.INFO, "Older");
        JEventLog newer = createEvent(host, EventLogSeverity.INFO, "Newer");

        listLogs(user.getId().toString(), host.getId().toString(), "?order=ASC", user)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                older.getId().toString(),
                                                newer.getId().toString())));
    }

    @Test
    void lockedCallerCanListLogs() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        user.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(user);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())));

        assertReadEventOnCallerHost(user, 2);
    }

    @Test
    void unverifiedCallerCanListLogs() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        user.setVerified(false);
        userRepository.saveAndFlush(user);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())));

        assertReadEventOnCallerHost(user, 2);
    }

    @Test
    void bannedCallerHostCanListLogs() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost callerHost = createHost(user, CLIENT_IP);
        callerHost.setStatus(HostStatus.BANNED);
        hostRepository.saveAndFlush(callerHost);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(event.getId().toString())));

        assertReadEventOnCallerHost(user, 2);
        assertThat(hostRepository.findById(callerHost.getId()).orElseThrow().getStatus())
                .isEqualTo(HostStatus.BANNED);
    }

    @Test
    void secondReadReusesCallerHost() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk());
        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isOk());

        assertThat(hostRepository.count()).isEqualTo(2);
        assertThat(eventLogRepository.count()).isEqualTo(2);
    }

    @Test
    void guestCannotListAnotherUsersHostLogs() throws Exception {
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("jane", UserRole.GUEST);
        JHost host = createHost(other, HOST_IP);

        listLogs(other.getId().toString(), host.getId().toString(), "", guest)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(FORBIDDEN));

        assertNothingRecorded();
    }

    @Test
    void superuserCannotListAnotherSuperusersHostLogs() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser other = createUser("root", UserRole.SUPERUSER);
        JHost host = createHost(other, HOST_IP);

        listLogs(other.getId().toString(), host.getId().toString(), "", superuser)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(FORBIDDEN));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        perform(
                        getLogs(user.getId().toString(), host.getId().toString(), ""),
                        jwtTokenProvider.generateToken(user.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Insufficient privileges to access this resource"));

        assertNothingRecorded();
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        listLogs(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "", user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(guest, HOST_IP);
        String token = tokenFor(superuser);
        userRepository.delete(superuser);

        perform(getLogs(guest.getId().toString(), host.getId().toString(), ""), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void unknownHostIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        listLogs(user.getId().toString(), UUID.randomUUID().toString(), "", user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Host not found"));

        assertNothingRecorded();
    }

    @Test
    void hostOfAnotherAccountIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("jane", UserRole.GUEST);
        JHost host = createHost(other, HOST_IP);

        listLogs(user.getId().toString(), host.getId().toString(), "", user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Host not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedUserIdIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        listLogs("not-a-uuid", UUID.randomUUID().toString(), "", user)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: userId"));

        assertNothingRecorded();
    }

    @Test
    void malformedHostIdIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        listLogs(user.getId().toString(), "not-a-uuid", "", user)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: hostId"));

        assertNothingRecorded();
    }

    @Test
    void pageZeroIsBadRequest() throws Exception {
        assertBadPagination("?page=0");
    }

    @Test
    void sizeZeroIsBadRequest() throws Exception {
        assertBadPagination("?size=0");
    }

    @Test
    void sizeAboveMaximumIsBadRequest() throws Exception {
        assertBadPagination("?size=101");
    }

    @Test
    void pageBeyondOffsetLimitIsBadRequest() throws Exception {
        assertBadPagination("?page=2147483647&size=100");
    }

    @Test
    void nonNumericPageIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        listLogs(user.getId().toString(), host.getId().toString(), "?page=abc", user)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: page"));

        assertNothingRecorded();
    }

    @Test
    void nonJsonAcceptRecordsNothing() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        perform(
                        getLogs(user.getId().toString(), host.getId().toString(), "")
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(user))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingRecorded();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        perform(getLogs(UUID.randomUUID().toString(), UUID.randomUUID().toString(), ""), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void invalidTokenIsUnauthorized() throws Exception {
        perform(
                        getLogs(UUID.randomUUID().toString(), UUID.randomUUID().toString(), ""),
                        "not-a-jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        perform(
                        getLogs(user.getId().toString(), host.getId().toString(), ""),
                        jwtTokenProvider.generateToken(
                                user.getId().toString(), "GUEST", "198.51.100.9"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded();
    }

    @Test
    void trailingSlashIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        perform(getLogs(user.getId().toString(), host.getId().toString(), "/"), tokenFor(user))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Resource not found"));

        assertNothingRecorded();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        perform(
                        post("/users/{userId}/hosts/{hostId}/logs", user.getId(), host.getId()),
                        tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertNothingRecorded();
    }

    private void assertBadPagination(String query) throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        listLogs(user.getId().toString(), host.getId().toString(), query, user)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pagination parameters"));

        assertNothingRecorded();
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.findAll())
                .allSatisfy(host -> assertThat(host.getLastSeenAt()).isEqualTo(LAST_SEEN));
        assertThat(eventLogRepository.count()).isZero();
    }

    private void assertReadEventOnCallerHost(JUser caller, long totalEvents) {
        JHost callerHost =
                hostRepository
                        .findByUserIdAndIpAddress(caller.getId(), InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isEqualTo(totalEvents);
        assertThat(eventLogRepository.findAll())
                .filteredOn(event -> READ_EVENT.equals(event.getDescription()))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getHost().getId()).isEqualTo(callerHost.getId());
                    assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
                    assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
                });
    }

    private JUser createUser(String username, UserRole role) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username(username)
                        .password("hash")
                        .firstName("John")
                        .lastName("Doe")
                        .email(username + "@example.com")
                        .verified(true)
                        .role(role)
                        .build());
    }

    private JHost createHost(JUser user, String ipAddress) {
        return hostRepository.saveAndFlush(
                JHost.builder()
                        .user(user)
                        .ipAddress(InetAddress.ofLiteral(ipAddress))
                        .lastSeenAt(LAST_SEEN)
                        .build());
    }

    private JEventLog createEvent(JHost host, EventLogSeverity severity, String description) {
        return eventLogRepository.saveAndFlush(
                JEventLog.builder()
                        .host(host)
                        .userAgent("Seeded/1.0")
                        .severity(severity)
                        .description(description)
                        .build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private MockHttpServletRequestBuilder getLogs(String userId, String hostId, String query) {
        return get("/users/" + userId + "/hosts/" + hostId + "/logs" + query);
    }

    private ResultActions listLogs(String userId, String hostId, String query, JUser caller)
            throws Exception {
        return perform(getLogs(userId, hostId, query), tokenFor(caller));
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
}
