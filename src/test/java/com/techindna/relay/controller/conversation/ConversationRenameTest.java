package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.techindna.relay.config.TestcontainersConfig;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class ConversationRenameTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String TITLE = "Three days in Lisbon";
    private static final String NEW_TITLE = "Lisbon in spring";
    private static final String CONVERSATION_NOT_FOUND = "Conversation not found";

    @Autowired private MockMvc mockMvc;

    @Autowired private UserRepository userRepository;

    @MockitoSpyBean private ConversationRepository conversationRepository;

    @Autowired private HostRepository hostRepository;

    @Autowired private EventLogRepository eventLogRepository;

    @Autowired private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void clean() {
        eventLogRepository.deleteAll();
        hostRepository.deleteAll();
        conversationRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void renamesConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(conversation.getId(), body(NEW_TITLE), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(conversation.getId().toString()))
                .andExpect(jsonPath("$.title").value(NEW_TITLE))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        JConversation stored = conversationRepository.findById(conversation.getId()).orElseThrow();
        assertThat(stored.getTitle()).isEqualTo(NEW_TITLE);
        assertThat(stored.getUpdatedAt()).isNotNull();
    }

    @Test
    void responseMatchesTheStoredConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        String renamed =
                rename(conversation.getId(), body(NEW_TITLE), tokenFor(caller))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        perform(get("/users/{userId}/conversations", caller.getId()), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data[0].updatedAt")
                                .value(JsonPath.<String>read(renamed, "$.updatedAt")));
    }

    @Test
    void renameIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(conversation.getId(), body(NEW_TITLE), tokenFor(caller)).andExpect(status().isOk());

        assertThat(hostRepository.count()).isOne();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.INFO);
        assertThat(event.getDescription())
                .isEqualTo("[CONVERSATION]: Conversation " + conversation.getId() + " renamed");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void titleIsStoredAsSent() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);
        String title = " Lisbon 🌞 ";

        rename(conversation.getId(), body(title), tokenFor(caller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(title));
    }

    @Test
    void hundredCodePointTitleIsAccepted() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(conversation.getId(), body("🌞".repeat(100)), tokenFor(caller))
                .andExpect(status().isOk());
    }

    @Test
    void blankTitleIsUnprocessable() throws Exception {
        assertUnprocessable(body("   "), "title is required and cannot be blank");
    }

    @Test
    void missingTitleIsUnprocessable() throws Exception {
        assertUnprocessable("{}", "title is required and cannot be blank");
    }

    @Test
    void titleOverHundredCharactersIsUnprocessable() throws Exception {
        assertUnprocessable(body("a".repeat(101)), "title must not exceed 100 characters");
    }

    @Test
    void nullCharacterIsUnprocessable() throws Exception {
        assertUnprocessable(
                body("Lisbon\\u0000"),
                "title must not contain null characters or malformed Unicode");
    }

    @Test
    void anotherUsersConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST));

        assertNotFound(conversation, tokenFor(caller), CONVERSATION_NOT_FOUND);
    }

    @Test
    void superuserCannotRenameAGuestsConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST));

        assertNotFound(conversation, tokenFor(caller), CONVERSATION_NOT_FOUND);
    }

    @Test
    void unknownConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        rename(UUID.randomUUID(), body(NEW_TITLE), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertNothingRecorded();
    }

    @Test
    void conversationDeletedDuringRenameIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);
        doThrow(
                        new ObjectOptimisticLockingFailureException(
                                JConversation.class, conversation.getId()))
                .when(conversationRepository)
                .saveAndFlush(any());

        assertNotFound(conversation, tokenFor(caller), CONVERSATION_NOT_FOUND);
    }

    @Test
    void deletedCallerIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        String token = tokenFor(caller);
        userRepository.delete(caller);

        rename(UUID.randomUUID(), body(NEW_TITLE), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleRenamesOwnConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(
                        conversation.getId(),
                        body(NEW_TITLE),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isOk());
    }

    @Test
    void inactiveCallerRenames() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        rename(conversation.getId(), body(NEW_TITLE), tokenFor(caller)).andExpect(status().isOk());
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        assertForbidden(
                caller,
                conversation.getId(),
                "This account is locked and cannot rename conversations.",
                "[CONVERSATION]: Operation failed due to locked account");
        assertTitleKept(conversation);
    }

    @Test
    void lockedCallerIsForbiddenForAnUnknownConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        assertForbidden(
                caller,
                UUID.randomUUID(),
                "This account is locked and cannot rename conversations.",
                "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void unverifiedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        caller.setVerified(false);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        assertForbidden(
                caller,
                conversation.getId(),
                "Account has not been verified",
                "[CONVERSATION]: Operation failed due to unverified account");
        assertTitleKept(conversation);
    }

    @Test
    void bannedHostIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        hostRepository.saveAndFlush(
                JHost.builder()
                        .user(caller)
                        .ipAddress(InetAddress.ofLiteral(CLIENT_IP))
                        .status(HostStatus.BANNED)
                        .build());
        JConversation conversation = createConversation(caller);

        assertForbidden(
                caller,
                conversation.getId(),
                "Host " + CLIENT_IP + " is banned from accessing this account",
                "[CONVERSATION]: Operation failed due to banned host");
        assertTitleKept(conversation);
    }

    @Test
    void malformedConversationIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);

        perform(
                        patch("/conversations/not-a-uuid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(NEW_TITLE)),
                        tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: conversationId"));

        assertNothingRecorded();
    }

    @Test
    void missingBodyIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        perform(
                        patch("/conversations/{conversationId}", conversation.getId())
                                .contentType(MediaType.APPLICATION_JSON),
                        tokenFor(caller))
                .andExpect(status().isBadRequest());

        assertTitleKept(conversation);
    }

    @Test
    void nonJsonBodyIsUnsupported() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        perform(
                        patch("/conversations/{conversationId}", conversation.getId())
                                .contentType(MediaType.TEXT_PLAIN)
                                .content(NEW_TITLE),
                        tokenFor(caller))
                .andExpect(status().isUnsupportedMediaType());

        assertTitleKept(conversation);
    }

    @Test
    void nonJsonAcceptIsNotAcceptable() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        perform(
                        patch("/conversations/{conversationId}", conversation.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.TEXT_PLAIN)
                                .content(body(NEW_TITLE)),
                        tokenFor(caller))
                .andExpect(status().isNotAcceptable());

        assertTitleKept(conversation);
        assertNothingRecorded();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        rename(UUID.randomUUID(), body(NEW_TITLE), null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));
    }

    @Test
    void tokenFromAnotherIpIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(
                        conversation.getId(),
                        body(NEW_TITLE),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertTitleKept(conversation);
        assertNothingRecorded();
    }

    private void assertUnprocessable(String body, String message) throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST);
        JConversation conversation = createConversation(caller);

        rename(conversation.getId(), body, tokenFor(caller))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value(message));

        assertTitleKept(conversation);
        assertNothingRecorded();
    }

    private void assertForbidden(
            JUser caller, UUID conversationId, String message, String description)
            throws Exception {
        rename(conversationId, body(NEW_TITLE), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(message));

        JHost host =
                hostRepository
                        .findByUserAndIpAddress(caller, InetAddress.ofLiteral(CLIENT_IP))
                        .orElseThrow();
        assertThat(eventLogRepository.count()).isOne();
        JEventLog event = eventLogRepository.findAll().getFirst();
        assertThat(event.getHost().getId()).isEqualTo(host.getId());
        assertThat(event.getSeverity()).isEqualTo(EventLogSeverity.MEDIUM);
        assertThat(event.getDescription()).isEqualTo(description);
    }

    private void assertNotFound(JConversation conversation, String token, String message)
            throws Exception {
        rename(conversation.getId(), body(NEW_TITLE), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(message));

        assertTitleKept(conversation);
        assertNothingRecorded();
    }

    private void assertTitleKept(JConversation conversation) {
        JConversation kept = conversationRepository.findById(conversation.getId()).orElseThrow();
        assertThat(kept.getTitle()).isEqualTo(TITLE);
        assertThat(kept.getUpdatedAt()).isNull();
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

    private JConversation createConversation(JUser user) {
        return conversationRepository.saveAndFlush(
                JConversation.builder().user(user).title(TITLE).build());
    }

    private String tokenFor(JUser user) {
        return jwtTokenProvider.generateToken(
                user.getId().toString(), user.getRole().name(), CLIENT_IP);
    }

    private static String body(String title) {
        return "{\"title\":\"" + title + "\"}";
    }

    private ResultActions rename(UUID conversationId, String body, String token) throws Exception {
        return perform(
                patch("/conversations/{conversationId}", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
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
