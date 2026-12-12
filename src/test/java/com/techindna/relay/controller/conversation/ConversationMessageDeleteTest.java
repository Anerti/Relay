package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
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
class ConversationMessageDeleteTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String PROMPT = "Suggest a three-day itinerary for Lisbon.";
    private static final String ANSWER =
            "Start with Alfama and the castle on day one, Belém on day two, and Sintra on day three.";
    private static final String CONVERSATION_NOT_FOUND = "Conversation not found";
    private static final String CONVERSATION_MESSAGE_NOT_FOUND = "Conversation message not found";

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
    void softDeletesHumanPrompt() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage prompt = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, prompt, tokenFor(caller))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        JConversationMessage deleted =
                conversationMessageRepository.findById(prompt.getId()).orElseThrow();
        assertThat(deleted.getDeletedAt()).isNotNull();
        assertThat(deleted.getContent()).isEqualTo(PROMPT);
        assertThat(deleted.getIssuer()).isEqualTo(MessageIssuer.HUMAN);
        assertThat(deleted.getUpdatedAt()).isNull();
    }

    @Test
    void deletionIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, message, tokenFor(caller)).andExpect(status().isNoContent());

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
                .isEqualTo("[CONVERSATION]: Conversation message " + message.getId() + " deleted");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void softDeletesAgentReply() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage answer = createMessage(conversation, MessageIssuer.AGENT, ANSWER);

        deleteMessage(conversation, answer, tokenFor(caller)).andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(answer.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void otherMessagesOfTheConversationAreKept() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage deleted = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        JConversationMessage kept = createMessage(conversation, MessageIssuer.AGENT, ANSWER);

        deleteMessage(conversation, deleted, tokenFor(caller)).andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(kept.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNull();
    }

    @Test
    void secondDeleteIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage prompt = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, prompt, tokenFor(caller)).andExpect(status().isNoContent());
        deleteMessage(conversation, prompt, tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_MESSAGE_NOT_FOUND));

        assertThat(conversationMessageRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isOne();
    }

    @Test
    void messageOfAnotherConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage other =
                createMessage(createConversation(caller), MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, other, tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_MESSAGE_NOT_FOUND));

        assertMessageKept(other);
    }

    @Test
    void anotherUsersConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST, true));
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, message, tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertMessageKept(message);
    }

    @Test
    void superuserCannotDeleteAGuestsConversationMessage() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST, true));
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, message, tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertMessageKept(message);
    }

    @Test
    void superuserDeletesOwnConversationMessage() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, message, tokenFor(caller)).andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void unknownConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                UUID.randomUUID(),
                                UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertNothingRecorded();
    }

    @Test
    void unknownMessageIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                conversation.getId(),
                                UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_MESSAGE_NOT_FOUND));

        assertThat(conversationRepository.existsById(conversation.getId())).isTrue();
        assertNothingRecorded();
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);
        String token = tokenFor(caller);
        conversationMessageRepository.delete(message);
        conversationRepository.delete(conversation);
        userRepository.delete(caller);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                conversation.getId(),
                                message.getId()),
                        token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedConversationIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        delete("/conversations/not-a-uuid/messages/{messageId}", UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: conversationId"));

        assertNothingRecorded();
    }

    @Test
    void malformedMessageIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/not-a-uuid",
                                UUID.randomUUID()),
                        tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: messageId"));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleDeletesOwnConversationMessage() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                conversation.getId(),
                                message.getId()),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void inactiveCallerDeletes() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        deleteMessage(conversation, message, tokenFor(caller)).andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void acceptWithoutJsonStillDeletes() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        perform(
                        delete(
                                        "/conversations/{conversationId}/messages/{messageId}",
                                        conversation.getId(),
                                        message.getId())
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(caller))
                .andExpect(status().isNoContent());

        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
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
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                conversation.getId(),
                                message.getId()),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertMessageKept(message);
        assertNothingRecorded();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        JConversationMessage message = createMessage(conversation, MessageIssuer.HUMAN, PROMPT);

        perform(
                        put(
                                "/conversations/{conversationId}/messages/{messageId}",
                                conversation.getId(),
                                message.getId()),
                        tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertMessageKept(message);
        assertNothingRecorded();
    }

    private void assertUnauthorized(String token) throws Exception {
        perform(
                        delete(
                                "/conversations/{conversationId}/messages/{messageId}",
                                UUID.randomUUID(),
                                UUID.randomUUID()),
                        token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    private void assertMessageKept(JConversationMessage message) {
        JConversationMessage kept =
                conversationMessageRepository.findById(message.getId()).orElseThrow();
        assertThat(kept.getDeletedAt()).isNull();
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

    private ResultActions deleteMessage(
            JConversation conversation, JConversationMessage message, String token)
            throws Exception {
        return perform(
                delete(
                        "/conversations/{conversationId}/messages/{messageId}",
                        conversation.getId(),
                        message.getId()),
                token);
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
