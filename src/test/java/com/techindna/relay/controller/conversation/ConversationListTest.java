package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.ConversationMessageRepository;
import com.techindna.relay.repository.ConversationRepository;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JConversation;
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
class ConversationListTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String READ_EVENT = "[CONVERSATION]: Conversations read";
    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private ConversationRepository conversationRepository;

    @Autowired private ConversationMessageRepository conversationMessageRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        conversationMessageRepository.deleteAll();
        conversationRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void listsOwnConversationsNewestFirst() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation older = createConversation(caller, "Three days in Lisbon");
        JConversation newer = createConversation(caller, "Gradle build fails");

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())))
                .andExpect(jsonPath("$.data[0].title").value("Gradle build fails"))
                .andExpect(jsonPath("$.data[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.data[0].userId").doesNotExist())
                .andExpect(jsonPath("$.meta.page").value(1))
                .andExpect(jsonPath("$.meta.size").value(10))
                .andExpect(jsonPath("$.meta.total").value(2));
    }

    @Test
    void listsOnlyTheCallersConversations() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JUser other = createUser("alice", UserRole.GUEST, true);
        JConversation own = createConversation(caller, "Three days in Lisbon");
        createConversation(other, "Her own conversation");

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(own.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void renamedConversationShowsUpdatedAt() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        conversationRepository.saveAndFlush(
                JConversation.builder().user(caller).title("Trip planning").updatedAt(NOW).build());

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].title").value("Trip planning"))
                .andExpect(jsonPath("$.data[0].updatedAt").value(NOW.toString()));
    }

    @Test
    void noConversationsReturnsNullData() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.meta.total").value(0));
    }

    @Test
    void paginatesResults() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        createConversation(caller, "First");
        JConversation middle = createConversation(caller, "Second");
        createConversation(caller, "Third");

        listConversations(caller.getId().toString(), "?page=2&size=1", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.meta.page").value(2))
                .andExpect(jsonPath("$.meta.size").value(1))
                .andExpect(jsonPath("$.meta.total").value(3));
    }

    @Test
    void orderAscListsOldestFirst() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation older = createConversation(caller, "First");
        JConversation newer = createConversation(caller, "Second");

        listConversations(caller.getId().toString(), "?order=asc", caller)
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
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation older = createConversation(caller, "First");
        JConversation newer = createConversation(caller, "Second");

        listConversations(caller.getId().toString(), "?order=sideways", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())));
    }

    @Test
    void searchMatchesTitleCaseInsensitively() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation lisbon = createConversation(caller, "Three days in Lisbon");
        createConversation(caller, "Gradle build fails");

        listConversations(caller.getId().toString(), "?search=LISBON", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(lisbon.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void searchMatchesAnywhereInTheTitle() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller, "Three days in Lisbon");

        listConversationsSearching(caller.getId().toString(), "days in", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id").value(contains(conversation.getId().toString())));
    }

    @Test
    void searchKeepsTheNewestFirstOrderAndPaging() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation older = createConversation(caller, "Lisbon by tram");
        JConversation newer = createConversation(caller, "Lisbon in three days");
        createConversation(caller, "Gradle build fails");

        listConversations(caller.getId().toString(), "?search=lisbon", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(2));

        listConversations(caller.getId().toString(), "?search=lisbon&page=2&size=1", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(older.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(2));
    }

    @Test
    void searchDoesNotMatchAnotherUsersConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JUser other = createUser("alice", UserRole.GUEST, true);
        createConversation(other, "Three days in Lisbon");

        listConversations(caller.getId().toString(), "?search=lisbon", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.meta.total").value(0));
    }

    @Test
    void searchWithoutMatchReturnsNullData() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        createConversation(caller, "Three days in Lisbon");

        listConversations(caller.getId().toString(), "?search=madrid", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.meta.total").value(0));
    }

    @Test
    void blankSearchListsEveryConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        createConversation(caller, "Three days in Lisbon");
        createConversation(caller, "Gradle build fails");

        listConversationsSearching(caller.getId().toString(), "  ", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.meta.total").value(2));
    }

    @Test
    void searchDoesNotMatchAConversationWithoutTitle() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        conversationRepository.saveAndFlush(JConversation.builder().user(caller).build());

        listConversations(caller.getId().toString(), "?search=lisbon", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()));

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].title").value(nullValue()));
    }

    @Test
    void searchUnderscoreMatchesLiterally() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation underscore = createConversation(caller, "build_gradle help");
        createConversation(caller, "buildXgradle help");

        listConversations(caller.getId().toString(), "?search=build_gradle", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(underscore.getId().toString())));
    }

    @Test
    void searchAboveMaximumLengthIsUnprocessable() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(caller.getId().toString(), "?search=" + "a".repeat(101), caller)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("search must not exceed 100 characters"));

        assertNothingRecorded();
    }

    @Test
    void searchWithDisallowedCharacterIsUnprocessable() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversationsSearching(caller.getId().toString(), "lisbon%", caller)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Search may only contain letters, digits, dot, @, underscore, hyphen, space, and éèê"));

        assertNothingRecorded();
    }

    @Test
    void invalidSearchIsRejectedBeforePagination() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        get("/conversations").param("search", "lisbon%").param("page", "0"),
                        tokenFor(caller))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Search may only contain letters, digits, dot, @, underscore, hyphen, space, and éèê"));

        assertNothingRecorded();
    }

    @Test
    void listingIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        createConversation(caller, "Three days in Lisbon");

        listConversations(caller.getId().toString(), "", caller).andExpect(status().isOk());

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription()).isEqualTo(READ_EVENT);
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void secondListingReusesHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(caller.getId().toString(), "", caller).andExpect(status().isOk());
        listConversations(caller.getId().toString(), "", caller).andExpect(status().isOk());

        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isEqualTo(2);
    }

    @Test
    void superuserListsOwnConversations() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(caller, "Three days in Lisbon");

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id").value(contains(conversation.getId().toString())));
    }

    @Test
    void superuserListsAGuestsConversations() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JUser guest = createUser("alice", UserRole.GUEST, true);
        JConversation conversation = createConversation(guest, "Her own conversation");

        listConversations(guest.getId().toString(), "", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id").value(contains(conversation.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void guestCannotListAnotherUsersConversations() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JUser other = createUser("alice", UserRole.GUEST, true);
        createConversation(other, "Her own conversation");

        listConversations(other.getId().toString(), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Cannot access this resource."));

        assertNothingRecorded();
    }

    @Test
    void superuserCannotListAnotherSuperusersConversations() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JUser other = createUser("root", UserRole.SUPERUSER, true);

        listConversations(other.getId().toString(), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Cannot access this resource."));

        assertNothingRecorded();
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(UUID.randomUUID().toString(), "", caller)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedUserIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations("not-a-uuid", "", caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: userId"));

        assertNothingRecorded();
    }

    @Test
    void missingUserIdListsTheCallersConversations() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller, "Lisbon");

        perform(get("/conversations"), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id").value(contains(conversation.getId().toString())));
    }

    @Test
    void oldPathIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(get("/users/{userId}/conversations", caller.getId()), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        get("/conversations"),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Insufficient privileges to access this resource"));

        assertNothingRecorded();
    }

    @Test
    void inactiveCallerLists() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);

        listConversations(caller.getId().toString(), "", caller).andExpect(status().isOk());
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot list conversations."));

        assertBlockedListLogged(caller, "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void unverifiedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, false);

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account has not been verified"));

        assertBlockedListLogged(
                caller, "[CONVERSATION]: Operation failed due to unverified account");
    }

    @Test
    void bannedHostIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(caller)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());

        listConversations(caller.getId().toString(), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertBlockedListLogged(caller, "[CONVERSATION]: Operation failed due to banned host");
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        String token = tokenFor(caller);
        userRepository.delete(caller);

        perform(get("/conversations"), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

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
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(caller.getId().toString(), "?page=abc", caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: page"));

        assertNothingRecorded();
    }

    @Test
    void acceptWithoutJsonIsNotAcceptable() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(get("/conversations").accept(MediaType.TEXT_PLAIN), tokenFor(caller))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingRecorded();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        assertUnauthorized(null);
    }

    @Test
    void invalidTokenIsUnauthorized() throws Exception {
        assertUnauthorized("not-a-jwt");
    }

    @Test
    void tokenWithoutSubjectIsUnauthorized() throws Exception {
        assertUnauthorized(jwtTokenProvider.generateToken(null, "GUEST", CLIENT_IP));
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        get("/conversations"),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded();
    }

    @Test
    void trailingSlashIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(get("/conversations/"), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Resource not found"));
    }

    private void assertBadPagination(String query) throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listConversations(caller.getId().toString(), query, caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pagination parameters"));

        assertNothingRecorded();
    }

    private void assertUnauthorized(String token) throws Exception {
        perform(get("/conversations"), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    private void assertBlockedListLogged(JUser caller, String description) {
        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    private JUser createUser(String username, UserRole role, boolean verified) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username(username)
                        .password("hash")
                        .firstName("John")
                        .lastName("Doe")
                        .email(username + "@example.com")
                        .verified(verified)
                        .role(role)
                        .build());
    }

    private JConversation createConversation(JUser user, String title) {
        return conversationRepository.saveAndFlush(
                JConversation.builder().user(user).title(title).build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private ResultActions listConversations(String userId, String query, JUser caller)
            throws Exception {
        return perform(
                get("/conversations?userId=" + userId + query.replaceFirst("^\\?", "&")),
                tokenFor(caller));
    }

    private ResultActions listConversationsSearching(String userId, String search, JUser caller)
            throws Exception {
        return perform(
                get("/conversations").param("userId", userId).param("search", search),
                tokenFor(caller));
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder, String token)
            throws Exception {
        return mockMvc.perform(
                builder.with(request -> {
                    request.setRemoteAddr(CLIENT_IP);
                    request.addHeader(HttpHeaders.USER_AGENT, USER_AGENT);
                    if (token != null) {
                        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
                    }
                    return request;
                }));
    }
}
