package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.jwt.JwtTokenProvider;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
class ConversationContinueTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String PROMPT = "And on day four?";
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static final String AI_ANSWER =
            "Start with Alfama and the castle on day one, Belém on day two, and Sintra on day three.";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private ConversationRepository conversationRepository;

    @Autowired private ConversationMessageRepository conversationMessageRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @MockitoSpyBean private ChatModel chatModel;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        conversationMessageRepository.deleteAll();
        conversationRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void savesPromptAndReplyAndSendsTheNonDeletedHistory() throws Exception {
        JUser caller = createUser("jdoe");
        JConversation conversation = createConversation(caller);
        addMessage(conversation, MessageIssuer.HUMAN, "Itinerary for Lisbon?", null);
        addMessage(conversation, MessageIssuer.AGENT, "Three days.", null);
        addMessage(conversation, MessageIssuer.HUMAN, "forgotten", Instant.now());

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.issuer").value("agent"))
                .andExpect(jsonPath("$.content").value(AI_ANSWER))
                .andExpect(jsonPath("$.conversationId").value(conversation.getId().toString()));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        List<Message> sent =
                prompt.getValue().getInstructions().stream()
                        .filter(m -> m.getMessageType() != MessageType.SYSTEM)
                        .toList();
        assertThat(sent)
                .extracting(Message::getMessageType, Message::getText)
                .containsExactly(
                        tuple(MessageType.USER, "Itinerary for Lisbon?"),
                        tuple(MessageType.ASSISTANT, "Three days."),
                        tuple(MessageType.USER, PROMPT));

        List<JConversationMessage> messages =
                conversationMessageRepository.findAll(Sort.by("createdAt"));
        assertThat(messages).hasSize(5);
        assertThat(messages.get(3).getIssuer()).isEqualTo(MessageIssuer.HUMAN);
        assertThat(messages.get(3).getContent()).isEqualTo(PROMPT);
        assertThat(messages.get(4).getIssuer()).isEqualTo(MessageIssuer.AGENT);

        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription())
                .isEqualTo("[CONVERSATION]: Prompt sent to conversation " + conversation.getId());
    }

    @Test
    void conversationOfAnotherUserIsNotFound() throws Exception {
        JUser owner = createUser("owner");
        JUser caller = createUser("jdoe");
        JConversation conversation = createConversation(owner);

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Conversation not found"));

        assertThat(hostRepository.count()).isZero();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void lockedCallerIsForbiddenBeforeAnyLlmCall() throws Exception {
        JUser caller = createUser("jdoe");
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "This account is locked and cannot continue conversations."));

        assertThat(eventLogRepository.findAll().getFirst().getDescription())
                .isEqualTo("[CONVERSATION]: Operation failed due to locked account");
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void failedReplySavesNothing() throws Exception {
        JUser caller = createUser("jdoe");
        JConversation conversation = createConversation(caller);
        doThrow(new IllegalStateException("model down")).when(chatModel).call(any(Prompt.class));

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to generate a reply, please try again later"));

        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void onlyTheNewestHundredMessagesReachTheModel() throws Exception {
        JUser caller = createUser("jdoe");
        JConversation conversation = createConversation(caller);
        addMessage(conversation, MessageIssuer.HUMAN, "oldest", null);
        for (int i = 0; i < 100; i++) {
            addMessage(conversation, MessageIssuer.HUMAN, "message " + i, null);
        }

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isCreated());

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues())
                .flatExtracting(Prompt::getInstructions)
                .extracting(Message::getText)
                .contains("message 0", "message 99")
                .doesNotContain("oldest");
    }

    @Test
    void conversationDeletedDuringTheReplyIsNotFound() throws Exception {
        JUser caller = createUser("jdoe");
        JConversation conversation = createConversation(caller);
        doAnswer(
                        invocation -> {
                            conversationRepository.deleteById(conversation.getId());
                            return invocation.callRealMethod();
                        })
                .when(chatModel)
                .call(any(Prompt.class));

        continueConversation(conversation.getId(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Conversation not found"));

        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void blankContentIsUnprocessable() throws Exception {
        JUser caller = createUser("jdoe");

        continueConversation(UUID.randomUUID(), "  ", tokenFor(caller))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("content is required and cannot be blank"));
    }

    private JUser createUser(String username) {
        return userRepository.saveAndFlush(
                JUser.builder()
                        .username(username)
                        .password("hash")
                        .firstName("John")
                        .lastName("Doe")
                        .email(username + "@example.com")
                        .verified(true)
                        .role(UserRole.GUEST)
                        .build());
    }

    private JConversation createConversation(JUser user) {
        return conversationRepository.saveAndFlush(
                JConversation.builder().user(user).title("Lisbon").build());
    }

    private void addMessage(
            JConversation conversation, MessageIssuer issuer, String content, Instant deletedAt) {
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .issuer(issuer)
                        .content(content)
                        .deletedAt(deletedAt)
                        .build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private ResultActions continueConversation(UUID conversationId, String token) throws Exception {
        return continueConversation(conversationId, PROMPT, token);
    }

    private ResultActions continueConversation(UUID conversationId, String content, String token)
            throws Exception {
        return mockMvc.perform(
                post("/conversations/" + conversationId)
                        .with(r -> {
                            r.setRemoteAddr(CLIENT_IP);
                            return r;
                        })
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("content", content))));
    }
}
