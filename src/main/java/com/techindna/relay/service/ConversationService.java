package com.techindna.relay.service;

import com.techindna.relay.controller.dto.ConversationInput;
import com.techindna.relay.controller.dto.ConversationMessageInput;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.MessageIssuer;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.NotFoundException;
import com.techindna.relay.repository.ConversationMessageRepository;
import com.techindna.relay.repository.ConversationRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JConversation;
import com.techindna.relay.repository.model.JConversationMessage;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.RBACRules;
import com.techindna.relay.service.ai.AiService;
import com.techindna.relay.service.dto.AuthorizedAccount;
import com.techindna.relay.service.dto.Turn;
import com.techindna.relay.service.enums.Issuer;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.mapper.ConversationMapper;
import com.techindna.relay.service.mapper.ConversationMessageMapper;
import com.techindna.relay.validator.ConversationValidator;
import com.techindna.relay.validator.DataValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class ConversationService {

    private static final String CONVERSATION_NOT_FOUND = "Conversation not found";
    private static final String CONVERSATION_MESSAGE_NOT_FOUND = "Conversation message not found";
    private static final String USER_NOT_FOUND = "User not found";
    private static final PageRequest RECENT_HISTORY =
            PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt", "id"));

    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final UserRepository userRepository;
    private final ConversationValidator conversationValidator;
    private final DataValidator dataValidator;
    private final ConversationMapper conversationMapper;
    private final ConversationMessageMapper conversationMessageMapper;
    private final AiService aiService;
    private final HostEventService hostEventService;
    private final TransactionTemplate transactionTemplate;

    @Transactional(noRollbackFor = ForbiddenException.class)
    public PageResponse<Conversation> listConversations(
            UUID userId,
            String search,
            String order,
            int page,
            int size,
            Authentication authentication,
            HttpServletRequest request) {
        dataValidator.validateSearchString(search);

        AuthorizedAccount account = authorizeAccount(userId, page, size, authentication);

        JHost host = hostEventService.recordHost(account.caller(), request);
        assertAllowed(
                account.caller(),
                host,
                "This account is locked and cannot list conversations.",
                request);

        PageResponse<Conversation> conversations =
                conversationMapper.toPageResponse(
                        conversationRepository.findByUserIdAndSearch(
                                account.user().getId(),
                                (search == null || search.isBlank())
                                        ? null
                                        : search.toLowerCase(Locale.ROOT),
                                PageRequest.of(
                                        page - 1,
                                        size,
                                        Sort.by(
                                                "asc".equalsIgnoreCase(order)
                                                        ? Sort.Direction.ASC
                                                        : Sort.Direction.DESC,
                                                "createdAt",
                                                "id"))),
                        page,
                        size);

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[CONVERSATION]: Conversations read", request);

        return conversations;
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public PageResponse<ConversationMessage> listConversationMessages(
            UUID userId,
            UUID conversationId,
            String order,
            int page,
            int size,
            Authentication authentication,
            HttpServletRequest request) {
        AuthorizedAccount account = authorizeAccount(userId, page, size, authentication);

        conversationRepository
                .findByIdAndUserId(conversationId, account.user().getId())
                .orElseThrow(() -> new NotFoundException(CONVERSATION_NOT_FOUND));

        JHost host = hostEventService.recordHost(account.caller(), request);
        assertAllowed(
                account.caller(),
                host,
                "This account is locked and cannot read conversations.",
                request);

        PageResponse<ConversationMessage> messages =
                conversationMessageMapper.toPageResponse(
                        conversationMessageRepository.findByConversationIdAndDeletedAtIsNull(
                                conversationId,
                                PageRequest.of(
                                        page - 1,
                                        size,
                                        Sort.by(
                                                "desc".equalsIgnoreCase(order)
                                                        ? Sort.Direction.DESC
                                                        : Sort.Direction.ASC,
                                                "createdAt",
                                                "id"))),
                        page,
                        size);

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation " + conversationId + " read",
                request);

        return messages;
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public Conversation renameConversation(
            UUID conversationId,
            ConversationInput input,
            Authentication authentication,
            HttpServletRequest request) {
        conversationValidator.validateTitle(input);

        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(
                caller, host, "This account is locked and cannot rename conversations.", request);

        JConversation conversation =
                conversationRepository
                        .findByIdAndUserId(conversationId, caller.getId())
                        .orElseThrow(() -> new NotFoundException(CONVERSATION_NOT_FOUND));

        conversation.setTitle(input.title());
        conversation.setUpdatedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        try {
            conversationRepository.saveAndFlush(conversation);
        } catch (OptimisticLockingFailureException e) {
            throw new NotFoundException(CONVERSATION_NOT_FOUND);
        }

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation " + conversationId + " renamed",
                request);

        return conversationMapper.toDomain(conversation);
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public void deleteConversation(
            UUID conversationId, Authentication authentication, HttpServletRequest request) {
        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(
                caller, host, "This account is locked and cannot delete conversations.", request);

        if (conversationRepository.deleteByIdAndUserId(conversationId, caller.getId()) == 0) {
            throw new NotFoundException(CONVERSATION_NOT_FOUND);
        }

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation " + conversationId + " deleted",
                request);
    }

    @Transactional
    public void deleteConversationMessage(
            UUID conversationId,
            UUID messageId,
            Authentication authentication,
            HttpServletRequest request) {
        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);

        if (conversationMessageRepository.softDelete(
                        messageId, conversationId, caller.getId(), Instant.now())
                == 0) {
            conversationRepository
                    .findByIdAndUserId(conversationId, caller.getId())
                    .orElseThrow(() -> new NotFoundException(CONVERSATION_NOT_FOUND));
            throw new NotFoundException(CONVERSATION_MESSAGE_NOT_FOUND);
        }

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation message " + messageId + " deleted",
                request);
    }

    public ConversationMessage createConversation(
            ConversationMessageInput input,
            Authentication authentication,
            HttpServletRequest request) {
        conversationValidator.validatePrompt(input);

        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(
                caller, host, "This account is locked and cannot start conversations.", request);

        String title = aiService.generateTitle(input.content());
        String reply = aiService.generateReply(List.of(new Turn(Issuer.USER, input.content())));

        return transactionTemplate.execute(
                _ -> save(caller, host, title, input.content(), reply, request));
    }

    public ConversationMessage continueConversation(
            UUID conversationId,
            ConversationMessageInput input,
            Authentication authentication,
            HttpServletRequest request) {
        conversationValidator.validatePrompt(input);

        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        conversationRepository
                .findByIdAndUserId(conversationId, caller.getId())
                .orElseThrow(() -> new NotFoundException(CONVERSATION_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(
                caller, host, "This account is locked and cannot continue conversations.", request);

        String reply = aiService.generateReply(getHistory(conversationId, input.content()));

        return transactionTemplate.execute(_ -> {
            JConversation conversation =
                    conversationRepository
                            .findByIdAndUserId(conversationId, caller.getId())
                            .orElseThrow(() -> new NotFoundException(CONVERSATION_NOT_FOUND));
            JConversationMessage answer = saveExchange(conversation, input.content(), reply);
            hostEventService.logEvent(
                    host,
                    EventLogSeverity.INFO,
                    "[CONVERSATION]: Prompt sent to conversation " + conversationId,
                    request);
            return conversationMessageMapper.toDomain(answer);
        });
    }

    private List<Turn> getHistory(UUID conversationId, String prompt) {
        return Stream.concat(
                        conversationMessageRepository
                                .findByConversationIdAndDeletedAtIsNull(
                                        conversationId, RECENT_HISTORY)
                                .getContent()
                                .reversed()
                                .stream()
                                .map(message ->
                                        new Turn(
                                                message.getIssuer() == MessageIssuer.AGENT
                                                        ? Issuer.ASSISTANT
                                                        : Issuer.USER,
                                                message.getContent())),
                        Stream.of(new Turn(Issuer.USER, prompt)))
                .toList();
    }

    private JConversationMessage saveExchange(
            JConversation conversation, String prompt, String reply) {
        conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder().conversation(conversation).content(prompt).build());

        return conversationMessageRepository.saveAndFlush(
                JConversationMessage.builder()
                        .conversation(conversation)
                        .issuer(MessageIssuer.AGENT)
                        .content(reply)
                        .build());
    }

    private ConversationMessage save(
            JUser caller,
            JHost host,
            String title,
            String prompt,
            String reply,
            HttpServletRequest request) {
        JConversation conversation =
                conversationRepository.saveAndFlush(
                        JConversation.builder().user(caller).title(title).build());

        JConversationMessage answer = saveExchange(conversation, prompt, reply);

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation " + conversation.getId() + " started",
                request);

        return conversationMessageMapper.toDomain(answer);
    }

    private AuthorizedAccount authorizeAccount(
            UUID userId, int page, int size, Authentication authentication) {
        dataValidator.validatePagination(page, size);

        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JUser user =
                userId == null
                        ? caller
                        : userRepository
                                .findById(userId)
                                .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        RBACRules.authorize(
                RBACRules.roleOf(authentication), caller.getId(), user.getRole(), user.getId());

        return new AuthorizedAccount(caller, user);
    }

    private void assertAllowed(
            JUser caller, JHost host, String lockedMessage, HttpServletRequest request) {
        hostEventService.rejectLockedAccount(
                caller,
                host,
                EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to locked account",
                lockedMessage,
                request);
        hostEventService.rejectUnverifiedAccount(
                caller,
                host,
                EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to unverified account",
                "Account has not been verified",
                request);
        hostEventService.rejectBannedHost(
                host,
                EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to banned host",
                request);
    }
}
