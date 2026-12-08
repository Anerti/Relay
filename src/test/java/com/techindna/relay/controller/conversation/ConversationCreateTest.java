package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
class ConversationCreateTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String PROMPT = "Suggest a three-day itinerary for Lisbon.";
    private static final String AI_ANSWER =
            "Start with Alfama and the castle on day one, Belém on day two, and Sintra on day three.";
    private static final String INVALID_TEXT =
            "content must not contain null characters or malformed Unicode";
    private static final ObjectMapper MAPPER =
            JsonMapper.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();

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
    void startsConversationAndReturnsTheAiReply() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.conversationId").isNotEmpty())
                .andExpect(jsonPath("$.issuer").value("agent"))
                .andExpect(jsonPath("$.content").value(AI_ANSWER))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        JConversation conversation = conversationRepository.findAll().getFirst();
        assertThat(conversationRepository.count()).isOne();
        assertThat(conversation.getUser().getId()).isEqualTo(caller.getId());
        assertThat(conversation.getCreatedAt()).isNotNull();
        assertThat(conversation.getUpdatedAt()).isNull();
    }

    @Test
    void savesThePromptAndTheReplyAsConversationMessages() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        ResultActions result =
                startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

        JConversation conversation = conversationRepository.findAll().getFirst();
        List<JConversationMessage> messages =
                conversationMessageRepository.findAll(Sort.by("createdAt"));
        assertThat(messages).hasSize(2);
        result.andExpect(jsonPath("$.id").value(messages.getLast().getId().toString()))
                .andExpect(jsonPath("$.conversationId").value(conversation.getId().toString()));

        JConversationMessage prompt = messages.getFirst();
        assertThat(prompt.getConversation().getId()).isEqualTo(conversation.getId());
        assertThat(prompt.getIssuer()).isEqualTo(MessageIssuer.HUMAN);
        assertThat(prompt.getContent()).isEqualTo(PROMPT);
        assertThat(prompt.getUpdatedAt()).isNull();
        assertThat(prompt.getDeletedAt()).isNull();

        JConversationMessage reply = messages.getLast();
        assertThat(reply.getConversation().getId()).isEqualTo(conversation.getId());
        assertThat(reply.getIssuer()).isEqualTo(MessageIssuer.AGENT);
        assertThat(reply.getContent()).isEqualTo(AI_ANSWER);
        assertThat(reply.getUpdatedAt()).isNull();
        assertThat(reply.getDeletedAt()).isNull();
    }

    @Test
    void conversationIsTitledByTheAi() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(conversationRepository.findAll().getFirst().getTitle()).isEqualTo(AI_ANSWER);
    }

    @Test
    void longAiTitleIsTruncatedTo100CodePoints() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("T".repeat(150))))))
                .when(chatModel)
                .call(any(Prompt.class));

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(conversationRepository.findAll().getFirst().getTitle())
                .isEqualTo("T".repeat(100));
    }

    @Test
    void aiReplyWithUnpairedSurrogateIsCleaned() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        doReturn(
                        new ChatResponse(
                                List.of(
                                        new Generation(
                                                new AssistantMessage(
                                                        "ok\ud800done \ud83d\ude00")))))
                .when(chatModel)
                .call(any(Prompt.class));

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(
                        conversationMessageRepository
                                .findAll(Sort.by("createdAt"))
                                .getLast()
                                .getContent())
                .isEqualTo("okdone \ud83d\ude00");
    }

    @Test
    void startedConversationIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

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
                .isEqualTo(
                        "[CONVERSATION]: Conversation "
                                + conversationRepository.findAll().getFirst().getId()
                                + " started");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void secondConversationReusesHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());
        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(conversationRepository.count()).isEqualTo(2);
        assertThat(conversationMessageRepository.count()).isEqualTo(4);
        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isEqualTo(2);
    }

    @Test
    void promptIsStoredVerbatim() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        String prompt = "  Line one\n\tLine two  ";

        startConversation(body(prompt), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(
                        conversationMessageRepository
                                .findAll(Sort.by("createdAt"))
                                .getFirst()
                                .getContent())
                .isEqualTo(prompt);
    }

    @Test
    void promptAtMaxLengthIsAccepted() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body("a".repeat(4000)), tokenFor(caller)).andExpect(status().isCreated());
    }

    @Test
    void promptLengthCountsCodePoints() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        String prompt = "😀".repeat(4000);

        startConversation(body(prompt), tokenFor(caller)).andExpect(status().isCreated());

        assertThat(
                        conversationMessageRepository
                                .findAll(Sort.by("createdAt"))
                                .getFirst()
                                .getContent())
                .isEqualTo(prompt);
    }

    @Test
    void superuserStartsConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());
    }

    @Test
    void tokenWithoutRoleStartsConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(
                        body(PROMPT),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isCreated());
    }

    @Test
    void inactiveCallerStartsConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);

        startConversation(body(PROMPT), tokenFor(caller)).andExpect(status().isCreated());
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot start conversations."));

        assertBlockedStartLogged(caller, "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void unverifiedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, false);

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account has not been verified"));

        assertBlockedStartLogged(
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

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertBlockedStartLogged(caller, "[CONVERSATION]: Operation failed due to banned host");
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        String token = tokenFor(caller);
        userRepository.delete(caller);

        startConversation(body(PROMPT), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingSaved();
    }

    @Test
    void failedReplySavesNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        doThrow(new IllegalStateException("model down")).when(chatModel).call(any(Prompt.class));

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to generate a reply, please try again later"));

        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void failedTitleSavesNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        doCallRealMethod()
                .doThrow(new IllegalStateException("model down"))
                .when(chatModel)
                .call(any(Prompt.class));

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to generate a reply, please try again later"));

        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void toolCallLimitSavesNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        doReturn(
                        new ChatResponse(
                                List.of(
                                        new Generation(
                                                new AssistantMessage("partial"),
                                                ChatGenerationMetadata.builder()
                                                        .finishReason(
                                                                ToolCallLimitExceededException
                                                                        .FINISH_REASON)
                                                        .build()))))
                .when(chatModel)
                .call(any(Prompt.class));

        startConversation(body(PROMPT), tokenFor(caller))
                .andExpect(status().isInternalServerError())
                .andExpect(
                        jsonPath("$.message")
                                .value("Failed to generate a reply, please try again later"));

        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.count()).isZero();
    }

    @Test
    void missingContentIsUnprocessable() throws Exception {
        assertUnprocessable("{}", "content is required and cannot be blank");
    }

    @Test
    void nullContentIsUnprocessable() throws Exception {
        assertUnprocessable("{\"content\":null}", "content is required and cannot be blank");
    }

    @Test
    void emptyContentIsUnprocessable() throws Exception {
        assertUnprocessable(body(""), "content is required and cannot be blank");
    }

    @Test
    void blankContentIsUnprocessable() throws Exception {
        assertUnprocessable(body(" \n\t "), "content is required and cannot be blank");
    }

    @Test
    void tooLongContentIsUnprocessable() throws Exception {
        assertUnprocessable(body("a".repeat(4001)), "content must not exceed 4000 characters");
    }

    @Test
    void nulInContentIsUnprocessable() throws Exception {
        assertUnprocessable(body("a\u0000b"), INVALID_TEXT);
    }

    @Test
    void loneSurrogateInContentIsUnprocessable() throws Exception {
        assertUnprocessable(body("a\ud800b"), INVALID_TEXT);
    }

    @Test
    void missingBodyIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(post("/conversations").contentType(MediaType.APPLICATION_JSON), tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed."));

        assertNothingSaved();
    }

    @Test
    void malformedBodyIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation("{\"content\":", tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed."));

        assertNothingSaved();
    }

    @Test
    void oversizedBodyIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body("a".repeat(70_000)), tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request body is missing or malformed."));

        assertNothingSaved();
    }

    @Test
    void wrongContentTypeIsUnsupported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        post("/conversations").contentType(MediaType.TEXT_PLAIN).content(PROMPT),
                        tokenFor(caller))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("Unsupported content type."));

        assertNothingSaved();
    }

    @Test
    void acceptWithoutJsonIsNotAcceptableAndSavesNothing() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(
                        post("/conversations")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_PLAIN)
                                .content(body(PROMPT)),
                        tokenFor(caller))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.message").value("Not acceptable."));

        assertNothingSaved();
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

        startConversation(
                        body(PROMPT),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertNothingSaved();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(put("/conversations"), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));
    }

    private void assertUnprocessable(String body, String message) throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        startConversation(body, tokenFor(caller))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(message));

        assertNothingSaved();
    }

    private void assertUnauthorized(String token) throws Exception {
        startConversation(body(PROMPT), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingSaved();
    }

    private void assertBlockedStartLogged(JUser caller, String description) {
        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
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

    private void assertNothingSaved() {
        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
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

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private static String body(String content) {
        return MAPPER.writeValueAsString(Map.of("content", content));
    }

    private ResultActions startConversation(String body, String token) throws Exception {
        return perform(
                post("/conversations").contentType(MediaType.APPLICATION_JSON).content(body),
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
