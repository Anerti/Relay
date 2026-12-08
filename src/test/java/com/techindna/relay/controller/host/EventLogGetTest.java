package com.techindna.relay.controller.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.techindna.relay.service.GeoIpService;
import java.net.InetAddress;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest
@AutoConfigureMockMvc
class EventLogGetTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String GEOIP_HOST_IP = "203.0.113.42";
    private static final String HOST_IP = "198.51.100.1";
    private static final String USER_AGENT = "EventLogGetTest/1.0";
    private static final String FORBIDDEN = "Cannot access this resource.";
    private static final Instant LAST_SEEN =
            Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @MockitoSpyBean private GeoIpService geoIpService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void guestGetsOwnLogWithHostGeoIpDetails() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, GEOIP_HOST_IP);
        JEventLog event =
                createEvent(host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: invalid credentials");
        JEventLog stored = eventLogRepository.findById(event.getId()).orElseThrow();

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(event.getId().toString()))
                .andExpect(jsonPath("$.hostId").doesNotExist())
                .andExpect(jsonPath("$.userAgent").value("Seeded/1.0"))
                .andExpect(jsonPath("$.severity").value("medium"))
                .andExpect(jsonPath("$.description").value("[LOGIN FAILED]: invalid credentials"))
                .andExpect(jsonPath("$.createdAt").value(stored.getCreatedAt().toString()))
                .andExpect(jsonPath("$.host.id").value(host.getId().toString()))
                .andExpect(jsonPath("$.host.ipAddress").value(GEOIP_HOST_IP))
                .andExpect(jsonPath("$.host.status").value("authorized"))
                .andExpect(jsonPath("$.host.lastSeenAt").value(LAST_SEEN.toString()))
                .andExpect(jsonPath("$.host.updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.host.continent").value("Europe"))
                .andExpect(jsonPath("$.host.countryCode").value("PT"))
                .andExpect(jsonPath("$.host.country").value("Portugal"))
                .andExpect(jsonPath("$.host.city").value("Lisbon"))
                .andExpect(jsonPath("$.host.timezone").value("Europe/Lisbon"))
                .andExpect(jsonPath("$.host.latitude").value(38.7167))
                .andExpect(jsonPath("$.host.longitude").value(-9.1333))
                .andExpect(jsonPath("$.host.accuracyRadius").value(20))
                .andExpect(jsonPath("$.host.autonomousSystemNumber").value(3243))
                .andExpect(
                        jsonPath("$.host.autonomousSystemOrganization")
                                .value("MEO - SERVICOS DE COMUNICACOES E MULTIMEDIA S.A."))
                .andExpect(jsonPath("$.host.network").doesNotExist())
                .andExpect(jsonPath("$.host.postalCode").doesNotExist());

        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void failedGeoIpLookupReturnsNullGeoIpFields() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.host.ipAddress").value(HOST_IP))
                .andExpect(jsonPath("$.host.continent").value(nullValue()))
                .andExpect(jsonPath("$.host.countryCode").value(nullValue()))
                .andExpect(jsonPath("$.host.country").value(nullValue()))
                .andExpect(jsonPath("$.host.city").value(nullValue()))
                .andExpect(jsonPath("$.host.timezone").value(nullValue()))
                .andExpect(jsonPath("$.host.latitude").value(nullValue()))
                .andExpect(jsonPath("$.host.longitude").value(nullValue()))
                .andExpect(jsonPath("$.host.accuracyRadius").value(nullValue()))
                .andExpect(jsonPath("$.host.autonomousSystemNumber").value(nullValue()))
                .andExpect(jsonPath("$.host.autonomousSystemOrganization").value(nullValue()));

        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void geoIpLookupRunsOutsideTheTransaction() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, GEOIP_HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");
        AtomicBoolean inTransaction = new AtomicBoolean(true);
        doAnswer(
                        invocation -> {
                            inTransaction.set(
                                    TransactionSynchronizationManager.isActualTransactionActive());
                            return invocation.callRealMethod();
                        })
                .when(geoIpService)
                .lookup(anyString());

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.host.city").value("Lisbon"));

        assertThat(inTransaction).isFalse();
        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void bannedHostShowsItsStatus() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        host.setStatus(HostStatus.BANNED);
        host.setUpdatedAt(LAST_SEEN);
        hostRepository.saveAndFlush(host);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.host.status").value("banned"))
                .andExpect(jsonPath("$.host.updatedAt").value(LAST_SEEN.toString()));
    }

    @Test
    void readingALogOfTheCurrentHostRecordsOnThatHost() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, CLIENT_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "[LOGIN]: Account signed in");

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(event.getId().toString()))
                .andExpect(jsonPath("$.host.lastSeenAt").value(LAST_SEEN.toString()));

        assertThat(hostRepository.count()).isEqualTo(1);
        assertThat(hostRepository.findById(host.getId()).orElseThrow().getLastSeenAt())
                .isAfter(LAST_SEEN);
        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void superuserGetsGuestLog() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(guest, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Guest event");

        getLog(guest, host, event.getId().toString(), superuser)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(event.getId().toString()));

        assertReadEventOnCallerHost(superuser, event, 2);
    }

    @Test
    void superuserGetsOwnLog() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JHost host = createHost(superuser, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Own event");

        getLog(superuser, host, event.getId().toString(), superuser)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(event.getId().toString()));

        assertReadEventOnCallerHost(superuser, event, 2);
    }

    @Test
    void lockedCallerCanGetLog() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        user.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(user);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user).andExpect(status().isOk());

        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void unverifiedCallerCanGetLog() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        user.setVerified(false);
        userRepository.saveAndFlush(user);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user).andExpect(status().isOk());

        assertReadEventOnCallerHost(user, event, 2);
    }

    @Test
    void bannedCallerHostCanGetLog() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost callerHost = createHost(user, CLIENT_IP);
        callerHost.setStatus(HostStatus.BANNED);
        hostRepository.saveAndFlush(callerHost);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user).andExpect(status().isOk());

        assertReadEventOnCallerHost(user, event, 2);
        assertThat(hostRepository.findById(callerHost.getId()).orElseThrow().getStatus())
                .isEqualTo(HostStatus.BANNED);
    }

    @Test
    void secondReadReusesCallerHost() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user).andExpect(status().isOk());
        getLog(user, host, event.getId().toString(), user).andExpect(status().isOk());

        assertThat(hostRepository.count()).isEqualTo(2);
        assertThat(eventLogRepository.count()).isEqualTo(3);
    }

    @Test
    void guestCannotGetAnotherUsersLog() throws Exception {
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("jane", UserRole.GUEST);
        JHost host = createHost(other, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(other, host, event.getId().toString(), guest)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(FORBIDDEN));

        assertNothingRecorded(1);
    }

    @Test
    void superuserCannotGetAnotherSuperusersLog() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser other = createUser("root", UserRole.SUPERUSER);
        JHost host = createHost(other, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(other, host, event.getId().toString(), superuser)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(FORBIDDEN));

        assertNothingRecorded(1);
    }

    @Test
    void tokenWithoutRoleIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        getRequest(
                                user.getId().toString(),
                                host.getId().toString(),
                                event.getId().toString()),
                        jwtTokenProvider.generateToken(user.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Insufficient privileges to access this resource"));

        assertNothingRecorded(1);
    }

    @Test
    void unknownRoleIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        getRequest(
                                user.getId().toString(),
                                host.getId().toString(),
                                event.getId().toString()),
                        jwtTokenProvider.generateToken(user.getId().toString(), "guest", CLIENT_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Insufficient privileges to access this resource"));

        assertNothingRecorded(1);
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        perform(
                        getRequest(
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString()),
                        tokenFor(user))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded(0);
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JUser guest = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(guest, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");
        String token = tokenFor(superuser);
        userRepository.delete(superuser);

        perform(
                        getRequest(
                                guest.getId().toString(),
                                host.getId().toString(),
                                event.getId().toString()),
                        token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded(1);
    }

    @Test
    void unknownHostIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        perform(
                        getRequest(
                                user.getId().toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString()),
                        tokenFor(user))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Host not found"));

        assertNothingRecorded(0);
    }

    @Test
    void hostOfAnotherAccountIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("jane", UserRole.GUEST);
        JHost host = createHost(other, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Host not found"));

        assertNothingRecorded(1);
    }

    @Test
    void unknownLogIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        getLog(user, host, UUID.randomUUID().toString(), user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Event log not found"));

        assertNothingRecorded(0);
    }

    @Test
    void logOfAnotherHostIsNotFound() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event =
                createEvent(createHost(user, "198.51.100.2"), EventLogSeverity.INFO, "Other host");

        getLog(user, host, event.getId().toString(), user)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Event log not found"));

        assertNothingRecorded(1);
    }

    @Test
    void malformedUserIdIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        perform(
                        getRequest(
                                "not-a-uuid",
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString()),
                        tokenFor(user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: userId"));

        assertNothingRecorded(0);
    }

    @Test
    void malformedHostIdIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);

        perform(
                        getRequest(
                                user.getId().toString(),
                                "not-a-uuid",
                                UUID.randomUUID().toString()),
                        tokenFor(user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: hostId"));

        assertNothingRecorded(0);
    }

    @Test
    void malformedLogIdIsBadRequest() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);

        getLog(user, host, "not-a-uuid", user)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: logId"));

        assertNothingRecorded(0);
    }

    @Test
    void nonJsonAcceptRecordsNothing() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        getRequest(
                                        user.getId().toString(),
                                        host.getId().toString(),
                                        event.getId().toString())
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(user))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingRecorded(1);
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        perform(
                        getRequest(
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString()),
                        null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void invalidTokenIsUnauthorized() throws Exception {
        perform(
                        getRequest(
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString()),
                        "not-a-jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        getRequest(
                                user.getId().toString(),
                                host.getId().toString(),
                                event.getId().toString()),
                        jwtTokenProvider.generateToken(
                                user.getId().toString(), "GUEST", "198.51.100.9"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded(1);
    }

    @Test
    void trailingSlashIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        get(
                                "/users/{userId}/hosts/{hostId}/logs/{logId}/",
                                user.getId(),
                                host.getId(),
                                event.getId()),
                        tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertNothingRecorded(1);
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser user = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(user, HOST_IP);
        JEventLog event = createEvent(host, EventLogSeverity.INFO, "Event");

        perform(
                        delete(
                                "/users/{userId}/hosts/{hostId}/logs/{logId}",
                                user.getId(),
                                host.getId(),
                                event.getId()),
                        tokenFor(user))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertThat(eventLogRepository.existsById(event.getId())).isTrue();
        assertNothingRecorded(1);
    }

    private void assertNothingRecorded(long seededEvents) {
        assertThat(hostRepository.findAll())
                .allSatisfy(host -> assertThat(host.getLastSeenAt()).isEqualTo(LAST_SEEN));
        assertThat(eventLogRepository.count()).isEqualTo(seededEvents);
    }

    private void assertReadEventOnCallerHost(JUser caller, JEventLog read, long totalEvents) {
        JHost callerHost =
                hostRepository
                        .findByUserIdAndIpAddress(caller.getId(), InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isEqualTo(totalEvents);
        assertThat(eventLogRepository.findAll())
                .filteredOn(event ->
                        ("[HOST]: Event log " + read.getId() + " read")
                                .equals(event.getDescription()))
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

    private MockHttpServletRequestBuilder getRequest(String userId, String hostId, String logId) {
        return get("/users/" + userId + "/hosts/" + hostId + "/logs/" + logId);
    }

    private ResultActions getLog(JUser owner, JHost host, String logId, JUser caller)
            throws Exception {
        return perform(
                getRequest(owner.getId().toString(), host.getId().toString(), logId),
                tokenFor(caller));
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
