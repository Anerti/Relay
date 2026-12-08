package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.MessageIssuer;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.ConversationMessageRepository;
import com.techindna.relay.repository.ConversationRepository;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JConversation;
import com.techindna.relay.repository.model.JConversationMessage;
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
class ConversationMessageListTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String PROMPT = "Suggest a three-day itinerary for Lisbon.";
    private static final String ANSWER =
            "Start with Alfama and the castle on day one, Belém on day two, and Sintra on day three.";
    private static final String CONVERSATION_NOT_FOUND = "Conversation not found";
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
    void listsConversationMessagesOldestFirst() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage prompt = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        JConversationMessage reply = createMessage(conversation, MessageIssuer.AGENT, ANSWER);

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                prompt.getId().toString(),
                                                reply.getId().toString())))
                .andExpect(
                        jsonPath("$.data[0].conversationId").value(conversation.getId().toString()))
                .andExpect(jsonPath("$.data[0].issuer").value("human"))
                .andExpect(jsonPath("$.data[0].content").value(PROMPT))
                .andExpect(jsonPath("$.data[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.data[0].deletedAt").doesNotExist())
                .andExpect(jsonPath("$.data[1].issuer").value("agent"))
                .andExpect(jsonPath("$.data[1].content").value(ANSWER))
                .andExpect(jsonPath("$.meta.page").value(1))
                .andExpect(jsonPath("$.meta.size").value(20))
                .andExpect(jsonPath("$.meta.total").value(2));
    }

    @Test
    void deletedMessagesAreNotListed() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage kept = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .content("Deleted prompt")
                        .deletedAt(NOW)
                        .build());

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(kept.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void messagesOfAnotherConversationAreNotListed() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage own = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        createMessage(createConversation(caller), MessageIssuer.HUMAN, "Another conversation");

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(own.getId().toString())))
                .andExpect(jsonPath("$.meta.total").value(1));
    }

    @Test
    void emptyConversationReturnsNullData() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listMessages(caller.getId().toString(), createConversation(caller), "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.meta.total").value(0));
    }

    @Test
    void editedMessageShowsUpdatedAt() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .content(PROMPT)
                        .updatedAt(NOW)
                        .build());

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].updatedAt").value(NOW.toString()));
    }

    @Test
    void paginatesResults() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        createMessage(conversation, MessageIssuer.HUMAN, "First");
        JConversationMessage middle = createMessage(conversation, MessageIssuer.AGENT, "Second");
        createMessage(conversation, MessageIssuer.HUMAN, "Third");

        listMessages(caller.getId().toString(), conversation, "?page=2&size=1", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(middle.getId().toString()))
                .andExpect(jsonPath("$.meta.page").value(2))
                .andExpect(jsonPath("$.meta.size").value(1))
                .andExpect(jsonPath("$.meta.total").value(3));
    }

    @Test
    void orderDescListsNewestFirst() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage older = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        JConversationMessage newer = createMessage(conversation, MessageIssuer.AGENT, ANSWER);

        listMessages(caller.getId().toString(), conversation, "?order=desc", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                newer.getId().toString(),
                                                older.getId().toString())));
    }

    @Test
    void unknownOrderListsOldestFirst() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage older = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        JConversationMessage newer = createMessage(conversation, MessageIssuer.AGENT, ANSWER);

        listMessages(caller.getId().toString(), conversation, "?order=sideways", caller)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[*].id")
                                .value(
                                        contains(
                                                older.getId().toString(),
                                                newer.getId().toString())));
    }

    @Test
    void readingIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk());

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription())
                .isEqualTo("[CONVERSATION]: Conversation " + conversation.getId() + " read");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void secondReadReusesHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk());
        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk());

        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isEqualTo(2);
    }

    @Test
    void superuserReadsOwnConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage prompt = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(prompt.getId().toString())));
    }

    @Test
    void superuserCannotReadAnotherUsersConversationUnderItsOwnAccount() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JUser other = createUser("alice", UserRole.GUEST, true);
        JConversation conversation = createConversation(other);
        createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        listMessages(caller.getId().toString(), conversation, "", caller)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertNothingRecorded();
    }

    @Test
    void superuserReadsAGuestsConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JUser guest = createUser("alice", UserRole.GUEST, true);
        JConversation conversation = createConversation(guest);
        JConversationMessage prompt = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        listMessages(guest.getId().toString(), conversation, "", caller)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(contains(prompt.getId().toString())));
    }

    @Test
    void guestCannotReadAnotherUsersConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JUser other = createUser("alice", UserRole.GUEST, true);
        JConversation conversation = createConversation(other);
        createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        listMessages(other.getId().toString(), conversation, "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Cannot access this resource."));

        assertNothingRecorded();
    }

    @Test
    void superuserCannotReadAnotherSuperusersConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JUser other = createUser("root", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(other);

        listMessages(other.getId().toString(), conversation, "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Cannot access this resource."));

        assertNothingRecorded();
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listMessages(UUID.randomUUID().toString(), createConversation(caller), "", caller)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedUserIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listMessages("not-a-uuid", createConversation(caller), "", caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: userId"));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}",
                                caller.getId(),
                                conversation.getId()),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Insufficient privileges to access this resource"));

        assertNothingRecorded();
    }

    @Test
    void inactiveCallerReads() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);

        listMessages(caller.getId().toString(), createConversation(caller), "", caller)
                .andExpect(status().isOk());
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        listMessages(caller.getId().toString(), createConversation(caller), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot read conversations."));

        assertBlockedReadLogged(caller, "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void unverifiedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, false);

        listMessages(caller.getId().toString(), createConversation(caller), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account has not been verified"));

        assertBlockedReadLogged(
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

        listMessages(caller.getId().toString(), createConversation(caller), "", caller)
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertBlockedReadLogged(caller, "[CONVERSATION]: Operation failed due to banned host");
    }

    @Test
    void anotherUsersConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JUser other = createUser("alice", UserRole.GUEST, true);

        listMessages(caller.getId().toString(), createConversation(other), "", caller)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertNothingRecorded();
    }

    @Test
    void unknownConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}",
                                caller.getId(),
                                UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertNothingRecorded();
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        String token = tokenFor(caller);
        conversationRepository.delete(conversation);
        userRepository.delete(caller);

        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}",
                                caller.getId(),
                                conversation.getId()),
                        token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedConversationIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(get("/users/{userId}/conversations/not-a-uuid", caller.getId()), tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: conversationId"));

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

        listMessages(caller.getId().toString(), createConversation(caller), "?page=abc", caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: page"));

        assertNothingRecorded();
    }

    @Test
    void paginationIsRejectedBeforeTheConversationIsLookedUp() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}?page=0",
                                caller.getId(),
                                UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pagination parameters"));

        assertNothingRecorded();
    }

    @Test
    void acceptWithoutJsonIsNotAcceptable() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(
                        get(
                                        "/users/{userId}/conversations/{conversationId}",
                                        caller.getId(),
                                        conversation.getId())
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(caller))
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
        JConversation conversation = createConversation(caller);

        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}",
                                caller.getId(),
                                conversation.getId()),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(
                        put(
                                "/users/{userId}/conversations/{conversationId}",
                                caller.getId(),
                                conversation.getId()),
                        tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertNothingRecorded();
    }

    private void assertBadPagination(String query) throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        listMessages(caller.getId().toString(), createConversation(caller), query, caller)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pagination parameters"));

        assertNothingRecorded();
    }

    private void assertUnauthorized(String token) throws Exception {
        perform(
                        get(
                                "/users/{userId}/conversations/{conversationId}",
                                UUID.randomUUID(),
                                UUID.randomUUID()),
                        token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    private void assertBlockedReadLogged(JUser caller, String description) {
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

    private JConversation createConversation(JUser user) {
        return conversationRepository.saveAndFlush(
                JConversation.builder().user(user).title("Three days in Lisbon").build());
    }

    private JConversationMessage createMessage(
            JConversation conversation, MessageIssuer issuer, String content) {
        return conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .issuer(issuer)
                        .content(content)
                        .build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private ResultActions listMessages(
            String userId, JConversation conversation, String query, JUser caller)
            throws Exception {
        return perform(
                get("/users/" + userId + "/conversations/" + conversation.getId() + query),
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
