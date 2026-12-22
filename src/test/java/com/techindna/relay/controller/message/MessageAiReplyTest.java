package com.techindna.relay.controller.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.MessageIssuer;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.MessageRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JMessage;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.jwt.JwtTokenProvider;
import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class MessageAiReplyTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String AI_ANSWER =
            "Start with Alfama and the castle on day one, Belém on day two, and Sintra on day three.";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private MessageRepository messageRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @MockitoSpyBean private ChatModel chatModel;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        messageRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void repliesToTheReceivedMessageOnTheCallersBehalf() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        ResultActions result =
                aiReply(target.getId().toString(), tokenFor(caller))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.id").isNotEmpty())
                        .andExpect(jsonPath("$.senderId").value(caller.getId().toString()))
                        .andExpect(jsonPath("$.receiverId").value(sender.getId().toString()))
                        .andExpect(jsonPath("$.replyTo").value(target.getId().toString()))
                        .andExpect(jsonPath("$.issuer").value("agent"))
                        .andExpect(jsonPath("$.content").value(AI_ANSWER))
                        .andExpect(jsonPath("$.createdAt").isNotEmpty())
                        .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        List<JMessage> stored = messageRepository.findAll();
        assertThat(stored).hasSize(2);
        JMessage reply =
                stored.stream()
                        .filter(m -> !m.getId().equals(target.getId()))
                        .findFirst()
                        .orElseThrow();
        result.andExpect(jsonPath("$.id").value(reply.getId().toString()));
        assertThat(reply.getSenderId()).isEqualTo(caller.getId());
        assertThat(reply.getReceiver().getId()).isEqualTo(sender.getId());
        assertThat(reply.getReplyTo()).isEqualTo(target.getId());
        assertThat(reply.getIssuer()).isEqualTo(MessageIssuer.AGENT);
        assertThat(reply.getContent()).isEqualTo(AI_ANSWER);
        assertThat(reply.getCreatedAt()).isNotNull();
        assertThat(reply.getUpdatedAt()).isNull();
        assertThat(reply.getDeletedAt()).isNull();
    }

    @Test
    void sendsTheConversationWithTheSenderToTheModel() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JUser third = createUser("bob", UserRole.GUEST);
        createMessage(sender, caller, "Hi John");
        createMessage(caller, sender, "Hi Alice");
        createMessage(sender, caller, "Sure, Friday works", MessageIssuer.AGENT, null);
        createMessage(caller, sender, "Great", MessageIssuer.AGENT, null);
        createMessage(sender, caller, "deleted", MessageIssuer.HUMAN, Instant.now());
        createMessage(caller, third, "Hi Bob");
        createMessage(third, caller, "Hi from Bob");
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        List<Message> sent =
                prompt.getValue().getInstructions().stream()
                        .filter(message -> message.getMessageType() != MessageType.SYSTEM)
                        .toList();
        assertThat(sent)
                .extracting(Message::getMessageType, Message::getText)
                .containsExactly(
                        tuple(MessageType.USER, "Hi John"),
                        tuple(MessageType.ASSISTANT, "Hi Alice"),
                        tuple(MessageType.USER, "Sure, Friday works"),
                        tuple(MessageType.ASSISTANT, "Great"),
                        tuple(MessageType.USER, "Are you free on Friday?"));
    }

    @Test
    void onlyTheNewestHundredMessagesReachTheModel() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        createMessage(sender, caller, "oldest");
        JMessage target = null;
        for (int i = 0; i < 100; i++) {
            target = createMessage(sender, caller, "message " + i);
        }

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues())
                .flatExtracting(Prompt::getInstructions)
                .extracting(Message::getText)
                .contains("message 0", "message 99")
                .doesNotContain("oldest");
    }

    @Test
    void compactsOlderMessagesAsAUserTurnWithoutTools() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        for (int i = 0; i < 25; i++) {
            createMessage(
                    i % 2 == 0 ? sender : caller, i % 2 == 0 ? caller : sender, "message " + i);
        }
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        Prompt summaryPrompt = prompts.getAllValues().get(0);
        Prompt replyPrompt = prompts.getAllValues().get(1);
        assertThat(toolCallbacksOf(summaryPrompt)).isEmpty();
        assertThat(toolCallbacksOf(replyPrompt)).isEmpty();
        assertThat(replyPrompt.getInstructions().getFirst().getText())
                .startsWith("You write the next reply in a direct conversation on Relay");

        List<Message> sent =
                replyPrompt.getInstructions().stream()
                        .filter(message -> message.getMessageType() != MessageType.SYSTEM)
                        .toList();
        assertThat(sent.getFirst().getMessageType()).isEqualTo(MessageType.USER);
        assertThat(sent.getFirst().getText()).startsWith("Summary of our earlier conversation:\n");

        List<Tuple> recent = new ArrayList<>();
        for (int i = 6; i < 25; i++) {
            recent.add(
                    tuple(i % 2 == 0 ? MessageType.USER : MessageType.ASSISTANT, "message " + i));
        }
        recent.add(tuple(MessageType.USER, "Are you free on Friday?"));
        assertThat(sent.subList(1, sent.size()))
                .extracting(Message::getMessageType, Message::getText)
                .containsExactlyElementsOf(recent);
    }

    @Test
    void replyIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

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
                .isEqualTo("[MESSAGE]: AI reply sent to " + sender.getId());
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void secondReplyReusesHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());
        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(messageRepository.count()).isEqualTo(3);
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isEqualTo(2);
    }

    @Test
    void messageSentByCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage message = createMessage(caller, sender, "Hi Alice");

        assertMessageNotFound(message.getId().toString(), tokenFor(caller));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void selfAddressedMessageIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JMessage message = createMessage(caller, caller, "Note to self");

        assertMessageNotFound(message.getId().toString(), tokenFor(caller));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void otherUsersMessageIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JMessage message =
                createMessage(
                        createUser("alice", UserRole.GUEST),
                        createUser("bob", UserRole.GUEST),
                        "Hi Bob");

        assertMessageNotFound(message.getId().toString(), tokenFor(caller));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void superuserCannotReplyToAnotherUsersMessage() throws Exception {
        JUser superuser = createUser("admin", UserRole.SUPERUSER);
        JMessage message =
                createMessage(
                        createUser("jdoe", UserRole.GUEST),
                        createUser("alice", UserRole.GUEST),
                        "Hi Alice");

        assertMessageNotFound(message.getId().toString(), tokenFor(superuser));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void deletedMessageIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        target.setDeletedAt(Instant.parse("2026-01-01T00:00:00Z"));
        messageRepository.saveAndFlush(target);

        assertMessageNotFound(target.getId().toString(), tokenFor(caller));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void messageWhoseSenderWasDeletedIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        userRepository.delete(sender);

        assertMessageNotFound(target.getId().toString(), tokenFor(caller));
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void unknownMessageIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertMessageNotFound(UUID.randomUUID().toString(), tokenFor(caller));
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        String token = tokenFor(caller);
        userRepository.delete(caller);

        aiReply(target.getId().toString(), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void malformedMessageIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        aiReply("not-a-uuid", tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: messageId"));

        assertNothingRecorded();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot send messages."));

        assertBlockedReplyLogged(caller, "[MESSAGE]: Send failed due to locked account");
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void bannedHostIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(caller)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertBlockedReplyLogged(caller, "[MESSAGE]: Send failed due to banned host");
        assertThat(messageRepository.count()).isOne();
    }

    @Test
    void inactiveCallerReplies() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);

        aiReply(target.getId().toString(), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(messageRepository.count()).isEqualTo(2);
    }

    @Test
    void tokenWithoutRoleReplies() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(
                        target.getId().toString(),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isCreated());

        assertThat(messageRepository.count()).isEqualTo(2);
    }

    @Test
    void failedReplySavesNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        doThrow(new IllegalStateException("model down")).when(chatModel).call(any(Prompt.class));

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to generate a reply, please try again later"));

        assertThat(messageRepository.count()).isOne();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void messageDeletedDuringTheReplyIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        doAnswer(
                        invocation -> {
                            JMessage stored =
                                    messageRepository.findById(target.getId()).orElseThrow();
                            stored.setDeletedAt(Instant.now());
                            messageRepository.saveAndFlush(stored);
                            return invocation.callRealMethod();
                        })
                .when(chatModel)
                .call(any(Prompt.class));

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Message not found"));

        assertThat(messageRepository.count()).isOne();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void senderDeletedDuringTheReplyIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        doAnswer(
                        invocation -> {
                            userRepository.delete(sender);
                            return invocation.callRealMethod();
                        })
                .when(chatModel)
                .call(any(Prompt.class));

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Message not found"));

        assertThat(messageRepository.count()).isOne();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void callerDeletedDuringTheReplyIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");
        doAnswer(
                        invocation -> {
                            userRepository.delete(caller);
                            return invocation.callRealMethod();
                        })
                .when(chatModel)
                .call(any(Prompt.class));

        aiReply(target.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Message not found"));

        assertThat(messageRepository.count()).isOne();
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void acceptWithoutJsonIsNotAcceptableAndRecordsNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        perform(
                        post("/messages/{messageId}/ai-reply", target.getId())
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(caller))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingRecorded();
        assertThat(messageRepository.count()).isOne();
        verify(chatModel, never()).call(any(Prompt.class));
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
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(
                        target.getId().toString(),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingRecorded();
        assertThat(messageRepository.count()).isOne();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        perform(put("/messages/{messageId}/ai-reply", target.getId()), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertNothingRecorded();
        assertThat(messageRepository.count()).isOne();
    }

    private List<ToolCallback> toolCallbacksOf(Prompt prompt) {
        List<ToolCallback> tools =
                ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks();
        return tools == null ? List.of() : tools;
    }

    private void assertMessageNotFound(String messageId, String token) throws Exception {
        aiReply(messageId, token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Message not found"));

        assertNothingRecorded();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    private void assertUnauthorized(String token) throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser sender = createUser("alice", UserRole.GUEST);
        JMessage target = createMessage(sender, caller, "Are you free on Friday?");

        aiReply(target.getId().toString(), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
        assertThat(messageRepository.count()).isOne();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    private void assertBlockedReplyLogged(JUser caller, String description) {
        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
        verify(chatModel, never()).call(any(Prompt.class));
    }

    private void assertNothingRecorded() {
        assertThat(hostRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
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

    private JMessage createMessage(JUser sender, JUser receiver, String content) {
        return createMessage(sender, receiver, content, MessageIssuer.HUMAN, null);
    }

    private JMessage createMessage(
            JUser sender, JUser receiver, String content, MessageIssuer issuer, Instant deletedAt) {
        return messageRepository.saveAndFlush(
                JMessage.builder()
                        .senderId(sender.getId())
                        .receiver(receiver)
                        .issuer(issuer)
                        .content(content)
                        .deletedAt(deletedAt)
                        .build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private ResultActions aiReply(String messageId, String token) throws Exception {
        return perform(post("/messages/{messageId}/ai-reply", messageId), token);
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
