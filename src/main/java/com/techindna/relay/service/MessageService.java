package com.techindna.relay.service;

import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.controller.dto.SendMessageInput;
import com.techindna.relay.entity.Message;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.MessageIssuer;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.NotFoundException;
import com.techindna.relay.repository.MessageRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JMessage;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.RBACRules;
import com.techindna.relay.service.ai.AiService;
import com.techindna.relay.service.dto.Turn;
import com.techindna.relay.service.enums.Issuer;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.mapper.MessageMapper;
import com.techindna.relay.validator.DataValidator;
import com.techindna.relay.validator.MessageValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class MessageService {

    private static final String SQL_STATE_FK_VIOLATION = "23503";
    private static final String USER_NOT_FOUND = "User not found";
    private static final String MESSAGE_NOT_FOUND = "Message not found";
    private static final PageRequest RECENT_HISTORY =
            PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "createdAt", "id"));

    private final MessageRepository messageRepository;
    private final UserRepository userRepository;
    private final MessageValidator messageValidator;
    private final DataValidator dataValidator;
    private final MessageMapper messageMapper;
    private final HostEventService hostEventService;
    private final AiService aiService;
    private final TransactionTemplate transactionTemplate;

    @Transactional(noRollbackFor = ForbiddenException.class)
    public PageResponse<Message> listMessages(
            UUID callerId,
            UUID userId,
            String order,
            int page,
            int size,
            Authentication authentication,
            HttpServletRequest request) {
        dataValidator.validatePagination(page, size);

        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JUser account =
                userRepository
                        .findById(callerId)
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        RBACRules.authorize(
                RBACRules.roleOf(authentication),
                caller.getId(),
                account.getRole(),
                account.getId());

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(caller, host, "View", request);

        PageResponse<Message> messages =
                messageMapper.toPageResponse(
                        messageRepository.findConversation(
                                account.getId(),
                                userId,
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
                "[MESSAGE]: Conversation read with " + userId,
                request);

        return messages;
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public Message sendMessage(
            UUID userId,
            SendMessageInput input,
            Authentication authentication,
            HttpServletRequest request) {
        messageValidator.validateSend(input);

        JUser sender =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JMessage message =
                JMessage.builder()
                        .senderId(sender.getId())
                        .receiver(
                                userRepository
                                        .findByIdAndVerifiedTrue(userId)
                                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND)))
                        .content(input.content())
                        .build();

        JHost host = hostEventService.recordHost(sender, request);
        assertAllowed(sender, host, "Send", request);

        try {
            messageRepository.saveAndFlush(message);
        } catch (DataIntegrityViolationException e) {
            if (e.getRootCause() instanceof SQLException sqlEx
                    && SQL_STATE_FK_VIOLATION.equals(sqlEx.getSQLState())) {
                throw new NotFoundException(USER_NOT_FOUND);
            }
            throw e;
        }

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[MESSAGE]: Message sent to " + userId, request);

        return messageMapper.toDomain(message);
    }

    public Message aiReply(
            UUID messageId, Authentication authentication, HttpServletRequest request) {
        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        JMessage message =
                messageRepository
                        .findReceivedMessage(messageId, caller.getId())
                        .orElseThrow(() -> new NotFoundException(MESSAGE_NOT_FOUND));

        JUser sender =
                userRepository
                        .findById(message.getSenderId())
                        .orElseThrow(() -> new NotFoundException(MESSAGE_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(caller, host, "Send", request);

        String reply = aiService.generateDirectReply(directHistory(caller.getId(), sender.getId()));

        return transactionTemplate.execute(
                _ -> saveAiReply(caller, sender, host, messageId, reply, request));
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public void deleteMessage(
            UUID messageId, Authentication authentication, HttpServletRequest request) {
        JUser caller =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new NotFoundException(USER_NOT_FOUND));

        messageRepository
                .findByIdAndSenderIdAndDeletedAtIsNull(messageId, caller.getId())
                .orElseThrow(() -> new NotFoundException(MESSAGE_NOT_FOUND));

        JHost host = hostEventService.recordHost(caller, request);
        assertAllowed(caller, host, "Delete", request);

        if (messageRepository.softDelete(messageId, caller.getId(), Instant.now()) == 0) {
            throw new NotFoundException(MESSAGE_NOT_FOUND);
        }

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[MESSAGE]: Message " + messageId + " deleted",
                request);
    }

    private List<Turn> directHistory(UUID callerId, UUID senderId) {
        return messageRepository
                .findConversation(callerId, senderId, RECENT_HISTORY)
                .getContent()
                .reversed()
                .stream()
                .map(message ->
                        new Turn(
                                callerId.equals(message.getSenderId())
                                        ? Issuer.ASSISTANT
                                        : Issuer.USER,
                                message.getContent()))
                .toList();
    }

    private Message saveAiReply(
            JUser caller,
            JUser sender,
            JHost host,
            UUID messageId,
            String reply,
            HttpServletRequest request) {
        messageRepository
                .findReceivedMessage(messageId, caller.getId())
                .orElseThrow(() -> new NotFoundException(MESSAGE_NOT_FOUND));

        JMessage message =
                messageMapper.toPersistenceModel(
                        caller.getId(), sender, messageId, MessageIssuer.AGENT, reply);

        try {
            messageRepository.saveAndFlush(message);
        } catch (DataIntegrityViolationException e) {
            if (e.getRootCause() instanceof SQLException sqlEx
                    && SQL_STATE_FK_VIOLATION.equals(sqlEx.getSQLState())) {
                throw new NotFoundException(MESSAGE_NOT_FOUND);
            }
            throw e;
        }

        hostEventService.logEvent(
                host,
                EventLogSeverity.INFO,
                "[MESSAGE]: AI reply sent to " + sender.getId(),
                request);

        return messageMapper.toDomain(message);
    }

    private void assertAllowed(JUser user, JHost host, String action, HttpServletRequest request) {
        hostEventService.rejectLockedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[MESSAGE]: " + action + " failed due to locked account",
                "This account is locked and cannot "
                        + action.toLowerCase(Locale.ROOT)
                        + " messages.",
                request);
        hostEventService.rejectBannedHost(
                host,
                EventLogSeverity.MEDIUM,
                "[MESSAGE]: " + action + " failed due to banned host",
                request);
    }
}
