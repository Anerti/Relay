package com.techindna.relay.controller.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
class ConversationDeleteTest extends TestcontainersConfig {

    private static final String CLIENT_IP = "203.0.113.7";
    private static final String USER_AGENT = "RelayTest/1.0";
    private static final String CONVERSATION_NOT_FOUND = "Conversation not found";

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
    void deletesConversationWithItsMessages() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);
        createMessage(conversation, MessageIssuer.HUMAN, "Suggest a three-day itinerary.");
        createMessage(conversation, MessageIssuer.AGENT, "Start with Alfama.");
        JConversationMessage deletedMessage =
                createMessage(conversation, MessageIssuer.HUMAN, "Deleted earlier.");
        deletedMessage.setDeletedAt(Instant.now());
        conversationMessageRepository.saveAndFlush(deletedMessage);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(conversationRepository.existsById(conversation.getId())).isFalse();
        assertThat(conversationMessageRepository.count()).isZero();
    }

    @Test
    void otherConversationsAreKept() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation deleted = createConversation(caller);
        JConversation kept = createConversation(caller);
        JConversationMessage keptMessage = createMessage(kept, MessageIssuer.HUMAN, "Keep me.");
        createMessage(deleted, MessageIssuer.HUMAN, "Delete me.");

        deleteConversation(deleted.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent());

        assertThat(conversationRepository.findAll())
                .extracting(JConversation::getId)
                .containsExactly(kept.getId());
        assertThat(conversationMessageRepository.findAll())
                .extracting(JConversationMessage::getId)
                .containsExactly(keptMessage.getId());
    }

    @Test
    void deletionIsLogged() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent());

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
                .isEqualTo("[CONVERSATION]: Conversation " + conversation.getId() + " deleted");
        assertThat(event.getUserAgent()).isEqualTo(USER_AGENT);
    }

    @Test
    void secondDeleteIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent());
        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertThat(eventLogRepository.count()).isOne();
    }

    @Test
    void superuserDeletesOwnConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent());

        assertThat(conversationRepository.count()).isZero();
    }

    @Test
    void anotherUsersConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST, true));

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertConversationKept(conversation);
        assertNothingRecorded();
    }

    @Test
    void superuserCannotDeleteAGuestsConversation() throws Exception {
        JUser caller = createUser("admin", UserRole.SUPERUSER, true);
        JConversation conversation = createConversation(createUser("alice", UserRole.GUEST, true));

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(CONVERSATION_NOT_FOUND));

        assertConversationKept(conversation);
        assertNothingRecorded();
    }

    @Test
    void unknownConversationIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        deleteConversation(UUID.randomUUID().toString(), tokenFor(caller))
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

        deleteConversation(conversation.getId().toString(), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));

        assertNothingRecorded();
    }

    @Test
    void malformedConversationIdIsBadRequest() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        deleteConversation("not-a-uuid", tokenFor(caller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid parameter: conversationId"));

        assertNothingRecorded();
    }

    @Test
    void tokenWithoutRoleDeletesOwnConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        deleteConversation(
                        conversation.getId().toString(),
                        jwtTokenProvider.generateToken(caller.getId().toString(), null, CLIENT_IP))
                .andExpect(status().isNoContent());

        assertThat(conversationRepository.count()).isZero();
    }

    @Test
    void inactiveCallerDeletes() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.INACTIVE);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isNoContent());

        assertThat(conversationRepository.count()).isZero();
    }

    @Test
    void lockedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot delete conversations."));

        assertConversationKept(conversation);
        assertBlockedDeleteLogged(caller, "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void lockedCallerIsForbiddenForAnUnknownConversation() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        caller.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(caller);

        deleteConversation(UUID.randomUUID().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("This account is locked and cannot delete conversations."));

        assertBlockedDeleteLogged(caller, "[CONVERSATION]: Operation failed due to locked account");
    }

    @Test
    void unverifiedCallerIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, false);
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Account has not been verified"));

        assertConversationKept(conversation);
        assertBlockedDeleteLogged(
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
        JConversation conversation = createConversation(caller);

        deleteConversation(conversation.getId().toString(), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Host "
                                                + CLIENT_IP
                                                + " is banned from accessing this account"));

        assertConversationKept(conversation);
        assertBlockedDeleteLogged(caller, "[CONVERSATION]: Operation failed due to banned host");
    }

    @Test
    void acceptWithoutJsonStillDeletes() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(
                        delete("/conversations/{conversationId}", conversation.getId())
                                .accept(MediaType.TEXT_PLAIN),
                        tokenFor(caller))
                .andExpect(status().isNoContent());

        assertThat(conversationRepository.count()).isZero();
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

        deleteConversation(
                        conversation.getId().toString(),
                        jwtTokenProvider.generateToken(
                                caller.getId().toString(), "GUEST", "198.51.100.1"))
                .andExpect(status().isForbidden())
                .andExpect(
                        jsonPath("$.message")
                                .value("Cannot access this resource from the current IP address."));

        assertConversationKept(conversation);
        assertNothingRecorded();
    }

    @Test
    void wrongMethodIsForbidden() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);
        JConversation conversation = createConversation(caller);

        perform(put("/conversations/{conversationId}", conversation.getId()), tokenFor(caller))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Insufficient privileges."));

        assertConversationKept(conversation);
        assertNothingRecorded();
    }

    @Test
    void trailingSlashIsNotFound() throws Exception {
        JUser caller = createUser("jdoe", UserRole.GUEST, true);

        perform(delete("/conversations/"), tokenFor(caller))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Resource not found"));

        assertNothingRecorded();
    }

    private void assertUnauthorized(String token) throws Exception {
        deleteConversation(UUID.randomUUID().toString(), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required."));

        assertNothingRecorded();
    }

    private void assertBlockedDeleteLogged(JUser caller, String description) {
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

    private void assertConversationKept(JConversation conversation) {
        assertThat(conversationRepository.existsById(conversation.getId())).isTrue();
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

    private ResultActions deleteConversation(String conversationId, String token) throws Exception {
        return perform(delete("/conversations/" + conversationId), token);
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
