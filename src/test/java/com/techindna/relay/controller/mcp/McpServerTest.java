package com.techindna.relay.controller.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.mcp.PaginationDefaults;
import com.techindna.relay.repository.ConversationMessageRepository;
import com.techindna.relay.repository.ConversationRepository;
import com.techindna.relay.repository.EventLogRepository;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.MessageRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JConversation;
import com.techindna.relay.repository.model.JConversationMessage;
import com.techindna.relay.repository.model.JEventLog;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.jwt.JwtTokenProvider;
import com.techindna.relay.service.UserService;
import com.techindna.relay.validator.DataValidator;
import java.net.InetAddress;
import java.util.Map;
import java.util.UUID;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class McpServerTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String OTHER_IP = "198.51.100.9";
    private static final String USER_AGENT = "RelayMcpClient/1.0";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private MessageRepository messageRepository;

    @Autowired private ConversationRepository conversationRepository;

    @Autowired private ConversationMessageRepository conversationMessageRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @Autowired private DataValidator dataValidator;

    @MockitoSpyBean private UserService userService;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        messageRepository.deleteAll();
        conversationMessageRepository.deleteAll();
        conversationRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        rpc("tools/list", Map.of(), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        rpc(
                        "tools/list",
                        Map.of(),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", OTHER_IP))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));
    }

    @Test
    void getIsNotAllowed() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        perform(get("/mcp"), tokenFor(caller)).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void acceptWithoutEventStreamIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        perform(
                        post("/mcp")
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.APPLICATION_JSON)
                                .content(
                                        JSON.writeValueAsString(
                                                Map.of(
                                                        "jsonrpc",
                                                        "2.0",
                                                        "id",
                                                        1,
                                                        "method",
                                                        "tools/list",
                                                        "params",
                                                        Map.of()))),
                        tokenFor(caller))
                .andExpect(status().isBadRequest());
    }

    @Test
    void pingAnswers() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        rpc("ping", Map.of(), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").exists());
    }

    @Test
    void initializeNamesTheServer() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        rpc(
                        "initialize",
                        Map.of(
                                "protocolVersion",
                                "2025-06-18",
                                "capabilities",
                                Map.of(),
                                "clientInfo",
                                Map.of("name", "test", "version", "1.0")),
                        tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.serverInfo.name").value("relay"))
                .andExpect(jsonPath("$.result.capabilities.tools").exists());
    }

    @Test
    void listsEveryToolExceptAuthMfaAndAccountDeletion() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        rpc("tools/list", Map.of(), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath(
                                "$.result.tools[*].name",
                                containsInAnyOrder(
                                        "listUsers",
                                        "getUser",
                                        "updateUser",
                                        "listHosts",
                                        "updateHostStatus",
                                        "listEventLogs",
                                        "getEventLog",
                                        "listMessages",
                                        "sendMessage",
                                        "deleteMessage",
                                        "listConversations",
                                        "listConversationMessages",
                                        "renameConversation",
                                        "deleteConversation",
                                        "deleteConversationMessage")));
    }

    @Test
    void superuserListsUsers() throws Exception {
        JUser admin = createUser("admin", UserRole.SUPERUSER);
        createUser("jdoe", UserRole.GUEST);

        JsonNode page = callTool("listUsers", Map.of("search", "jdoe"), admin);

        assertThat(page.at("/data/0/username").asString()).isEqualTo("jdoe");
        assertThat(page.at("/meta/total").asLong()).isOne();
    }

    @Test
    void guestCanListUsers() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        JsonNode page = callTool("listUsers", Map.of(), caller);

        assertThat(page.at("/data/0/username").asString()).isEqualTo("jdoe");
        assertThat(page.at("/data/0").has("email")).isFalse();
        assertThat(page.at("/meta/page").asInt()).isEqualTo(1);
        assertThat(page.at("/meta/size").asInt()).isEqualTo(10);
        assertThat(page.at("/meta/total").asLong()).isOne();
    }

    @Test
    void paginationDefaultsRejectInvalidConfiguration() {
        assertThrows(
                IllegalStateException.class, () -> new PaginationDefaults(dataValidator, 0, 10));
        assertThrows(
                IllegalStateException.class, () -> new PaginationDefaults(dataValidator, 1, 0));
        assertThrows(
                IllegalStateException.class, () -> new PaginationDefaults(dataValidator, 1, 101));
        assertThrows(
                IllegalStateException.class,
                () -> new PaginationDefaults(dataValidator, Integer.MAX_VALUE, 2));
    }

    @Test
    void getUserDefaultsToCaller() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        JsonNode user = callTool("getUser", Map.of(), caller);

        assertThat(user.at("/id").asString()).isEqualTo(caller.getId().toString());
        assertThat(user.at("/username").asString()).isEqualTo("jdoe");
        assertThat(user.has("password")).isFalse();
    }

    @Test
    void blankUserIdMeansCaller() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        JsonNode user = callTool("getUser", Map.of("userId", " "), caller);

        assertThat(user.at("/id").asString()).isEqualTo(caller.getId().toString());
    }

    @Test
    void malformedUserIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError("getUser", Map.of("userId", "self"), caller, "Invalid parameter: userId");
    }

    @Test
    void malformedHostIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "listEventLogs", Map.of("hostId", "self"), caller, "Invalid parameter: hostId");
    }

    @Test
    void malformedHostIdOnUpdateIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "updateHostStatus",
                Map.of("hostId", "mine", "status", "banned"),
                caller,
                "Invalid parameter: hostId");
    }

    @Test
    void malformedLogIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(caller, OTHER_IP);

        assertToolError(
                "getEventLog",
                Map.of("hostId", host.getId().toString(), "logId", "last"),
                caller,
                "Invalid parameter: logId");
    }

    @Test
    void malformedConversationIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "listMessages", Map.of("userId", "alice"), caller, "Invalid parameter: userId");
    }

    @Test
    void malformedReceiverIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "sendMessage",
                Map.of("userId", "alice", "content", "Hi Alice"),
                caller,
                "Invalid parameter: userId");

        assertThat(messageRepository.count()).isZero();
    }

    @Test
    void malformedMessageIdIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "deleteMessage",
                Map.of("messageId", "last"),
                caller,
                "Invalid parameter: messageId");
    }

    @Test
    void guestCannotGetAnotherUser() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("alice", UserRole.GUEST);

        assertToolError(
                "getUser",
                Map.of("userId", other.getId().toString()),
                caller,
                "Cannot access this resource.");
    }

    @Test
    void updateUserChangesProfileAndLogsCallerRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        JsonNode user = callTool("updateUser", Map.of("firstName", "Jane"), caller);

        assertThat(user.at("/firstName").asString()).isEqualTo("Jane");
        assertThat(userRepository.findById(caller.getId()).orElseThrow().getFirstName())
                .isEqualTo("Jane");
        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getDescription()).isEqualTo("[PROFILE]: Profile data changed");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void invalidInputIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "updateUser",
                Map.of("firstName", "a".repeat(101)),
                caller,
                "firstName must not exceed 100 characters");
    }

    @Test
    void listHostsDefaultsToCaller() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        createHost(caller, OTHER_IP);

        JsonNode page = callTool("listHosts", Map.of(), caller);

        assertThat(page.at("/data/0/ipAddress").asString()).isEqualTo(OTHER_IP);
    }

    @Test
    void updateHostStatusBansHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(caller, OTHER_IP);

        callTool(
                "updateHostStatus",
                Map.of("hostId", host.getId().toString(), "status", "banned"),
                caller);

        assertThat(hostRepository.findById(host.getId()).orElseThrow().getStatus())
                .isEqualTo(HostStatus.BANNED);
        assertThat(eventLogRepository.findAll().getFirst().getDescription())
                .isEqualTo("[HOST]: Host " + OTHER_IP + " banned");
    }

    @Test
    void listEventLogsOfHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(caller, OTHER_IP);
        JEventLog event = createEvent(host);

        JsonNode page =
                callTool("listEventLogs", Map.of("hostId", host.getId().toString()), caller);

        assertThat(page.at("/data/0/id").asString()).isEqualTo(event.getId().toString());
    }

    @Test
    void getEventLogWithHost() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JHost host = createHost(caller, OTHER_IP);
        JEventLog event = createEvent(host);

        JsonNode log =
                callTool(
                        "getEventLog",
                        Map.of(
                                "hostId",
                                host.getId().toString(),
                                "logId",
                                event.getId().toString()),
                        caller);

        assertThat(log.at("/description").asString()).isEqualTo("[LOGIN]: Account signed in");
        assertThat(log.at("/host/ipAddress").asString()).isEqualTo(OTHER_IP);
    }

    @Test
    void sendListAndDeleteMessage() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser receiver = createUser("alice", UserRole.GUEST);
        String receiverId = receiver.getId().toString();

        JsonNode message =
                callTool(
                        "sendMessage", Map.of("userId", receiverId, "content", "Hi Alice"), caller);
        String messageId = message.at("/id").asString();
        JsonNode page = callTool("listMessages", Map.of("userId", receiverId), caller);
        JsonNode deleted = callTool("deleteMessage", Map.of("messageId", messageId), caller);

        assertThat(message.at("/senderId").asString()).isEqualTo(caller.getId().toString());
        assertThat(page.at("/data/0/content").asString()).isEqualTo("Hi Alice");
        assertThat(deleted.asString()).isEqualTo("Message deleted");
        assertThat(
                        messageRepository
                                .findById(UUID.fromString(messageId))
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void lockedAccountCannotSendMessage() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser receiver = createUser("alice", UserRole.GUEST);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        assertToolError(
                "sendMessage",
                Map.of("userId", receiver.getId().toString(), "content", "Hi Alice"),
                caller,
                "This account is locked and cannot send messages.");

        assertThat(messageRepository.count()).isZero();
        assertBlockedEvent("[MESSAGE]: Send failed due to locked account");
    }

    @Test
    void bannedHostCannotSendMessage() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser receiver = createUser("alice", UserRole.GUEST);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(caller)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());

        assertToolError(
                "sendMessage",
                Map.of("userId", receiver.getId().toString(), "content", "Hi Alice"),
                caller,
                "Host " + CLIENT_IP + " is banned from accessing this account");

        assertThat(messageRepository.count()).isZero();
        assertBlockedEvent("[MESSAGE]: Send failed due to banned host");
    }

    @Test
    void unexpectedErrorIsHidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        doThrow(new IllegalStateException("SELECT password FROM relay_app.user"))
                .when(userService)
                .getUser(any(), any());

        assertToolError(
                "getUser", Map.of(), caller, "Something went wrong, please try again later");
    }

    @Test
    void listConversationsReturnsOwnConversations() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        conversationRepository.saveAndFlush(
                JConversation.builder().user(caller).title("Three days in Lisbon").build());

        JsonNode page = callTool("listConversations", Map.of(), caller);

        assertThat(page.at("/data/0/title").asString()).isEqualTo("Three days in Lisbon");
        assertThat(page.at("/meta/total").asLong()).isOne();
    }

    @Test
    void listConversationsFindsByTitle() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        conversationRepository.saveAndFlush(
                JConversation.builder().user(caller).title("Three days in Lisbon").build());
        conversationRepository.saveAndFlush(
                JConversation.builder().user(caller).title("Gradle build fails").build());

        JsonNode page = callTool("listConversations", Map.of("search", "LISBON"), caller);

        assertThat(page.at("/data/0/title").asString()).isEqualTo("Three days in Lisbon");
        assertThat(page.at("/meta/total").asLong()).isOne();
    }

    @Test
    void listConversationMessagesReturnsTheConversationMessages() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title("Three days in Lisbon").build());
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .content("Suggest a three-day itinerary for Lisbon.")
                        .build());

        JsonNode page =
                callTool(
                        "listConversationMessages",
                        Map.of("conversationId", conversation.getId().toString()),
                        caller);

        assertThat(page.at("/data/0/issuer").asString()).isEqualTo("HUMAN");
        assertThat(page.at("/data/0/content").asString())
                .isEqualTo("Suggest a three-day itinerary for Lisbon.");
        assertThat(page.at("/meta/total").asLong()).isOne();
    }

    @Test
    void listConversationMessagesRejectsAnotherUsersConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("alice", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(other).title("Her own conversation").build());

        assertToolError(
                "listConversationMessages",
                Map.of("conversationId", conversation.getId().toString()),
                caller,
                "Conversation not found");
    }

    @Test
    void renameConversationSetsTheTitle() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title("Three days in Lisbon").build());

        JsonNode renamed =
                callTool(
                        "renameConversation",
                        Map.of(
                                "conversationId",
                                conversation.getId().toString(),
                                "title",
                                "Lisbon in spring"),
                        caller);

        assertThat(renamed.get("title").asString()).isEqualTo("Lisbon in spring");
        assertThat(conversationRepository.findById(conversation.getId()).orElseThrow().getTitle())
                .isEqualTo("Lisbon in spring");
    }

    @Test
    void renameConversationRejectsABlankTitle() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "renameConversation",
                Map.of("conversationId", UUID.randomUUID().toString(), "title", " "),
                caller,
                "title is required and cannot be blank");
    }

    @Test
    void deleteConversationRemovesTheConversationAndItsMessages() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title("Three days in Lisbon").build());
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .content("Suggest a three-day itinerary for Lisbon.")
                        .build());

        JsonNode deleted =
                callTool(
                        "deleteConversation",
                        Map.of("conversationId", conversation.getId().toString()),
                        caller);

        assertThat(deleted.asString()).isEqualTo("Conversation deleted");
        assertThat(conversationRepository.count()).isZero();
        assertThat(conversationMessageRepository.count()).isZero();
        assertThat(eventLogRepository.findAll().getFirst().getDescription())
                .isEqualTo("[CONVERSATION]: Conversation " + conversation.getId() + " deleted");
    }

    @Test
    void deleteConversationRejectsAnotherUsersConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("alice", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(other).title("Her own conversation").build());

        assertToolError(
                "deleteConversation",
                Map.of("conversationId", conversation.getId().toString()),
                caller,
                "Conversation not found");

        assertThat(conversationRepository.count()).isOne();
    }

    @Test
    void malformedConversationIdOnDeleteIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "deleteConversation",
                Map.of("conversationId", "last"),
                caller,
                "Invalid parameter: conversationId");
    }

    @Test
    void deleteConversationMessageSoftDeletesIt() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title("Three days in Lisbon").build());
        JConversationMessage message =
                conversationMessageRepository.saveAndFlush(
                        JConversationMessage.builder()
                                .conversation(conversation)
                                .content("Suggest a three-day itinerary for Lisbon.")
                                .build());

        JsonNode deleted =
                callTool(
                        "deleteConversationMessage",
                        Map.of(
                                "conversationId", conversation.getId().toString(),
                                "messageId", message.getId().toString()),
                        caller);

        assertThat(deleted.asString()).isEqualTo("Conversation message deleted");
        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNotNull();
    }

    @Test
    void deleteConversationMessageRejectsAnotherUsersConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JUser other = createUser("alice", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(other).title("Her own conversation").build());
        JConversationMessage message =
                conversationMessageRepository.saveAndFlush(
                        JConversationMessage.builder()
                                .conversation(conversation)
                                .content("Her prompt")
                                .build());

        assertToolError(
                "deleteConversationMessage",
                Map.of(
                        "conversationId", conversation.getId().toString(),
                        "messageId", message.getId().toString()),
                caller,
                "Conversation not found");

        assertThat(
                        conversationMessageRepository
                                .findById(message.getId())
                                .orElseThrow()
                                .getDeletedAt())
                .isNull();
    }

    @Test
    void unknownConversationMessageOnDeleteIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title("Three days in Lisbon").build());

        assertToolError(
                "deleteConversationMessage",
                Map.of(
                        "conversationId", conversation.getId().toString(),
                        "messageId", UUID.randomUUID().toString()),
                caller,
                "Conversation message not found");
    }

    @Test
    void malformedMessageIdOnDeleteMessageIsReported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        assertToolError(
                "deleteConversationMessage",
                Map.of("conversationId", UUID.randomUUID().toString(), "messageId", "last"),
                caller,
                "Invalid parameter: messageId");
    }

    private JsonNode callTool(String tool, Map<String, Object> arguments, JUser caller)
            throws Exception {
        String body =
                rpc("tools/call", Map.of("name", tool, "arguments", arguments), tokenFor(caller))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.result.isError").value(false))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JSON.readTree(JSON.readTree(body).at("/result/content/0/text").asString());
    }

    private void assertToolError(
            String tool, Map<String, Object> arguments, JUser caller, String message)
            throws Exception {
        rpc("tools/call", Map.of("name", tool, "arguments", arguments), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true))
                .andExpect(jsonPath("$.result.content[0].text").value(message));
    }

    private void assertBlockedEvent(String description) {
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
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
                        .status(HostStatus.AUTHORIZED)
                        .build());
    }

    private JEventLog createEvent(JHost host) {
        return eventLogRepository.saveAndFlush(
                JEventLog.builder()
                        .host(host)
                        .userAgent("Seeded/1.0")
                        .severity(EventLogSeverity.INFO)
                        .description("[LOGIN]: Account signed in")
                        .build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private ResultActions rpc(String method, Map<String, Object> params, String token)
            throws Exception {
        return perform(
                post("/mcp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .content(
                                JSON.writeValueAsString(
                                        Map.of(
                                                "jsonrpc", "2.0", "id", 1, "method", method,
                                                "params", params))),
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
