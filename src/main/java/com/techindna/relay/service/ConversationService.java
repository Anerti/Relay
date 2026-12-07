package com.techindna.relay.service;

import com.techindna.relay.dto.ConversationMessageInput;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.MessageIssuer;
import com.techindna.relay.exception.http.NotFoundException;
import com.techindna.relay.repository.ConversationMessageRepository;
import com.techindna.relay.repository.ConversationRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JConversationMessage;
import com.techindna.relay.repository.model.JConversation;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.ai.AiService;
import com.techindna.relay.service.ai.Turn;
import com.techindna.relay.service.enums.Issuer;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.mapper.ConversationMessageMapper;
import com.techindna.relay.validator.ConversationValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final UserRepository userRepository;
    private final ConversationValidator conversationValidator;
    private final ConversationMessageMapper conversationMessageMapper;
    private final AiService aiService;
    private final HostEventService hostEventService;
    private final TransactionTemplate transactionTemplate;

    public ConversationMessage createConversation(
            ConversationMessageInput input, Authentication authentication, HttpServletRequest request) {
        conversationValidator.validatePrompt(input);

        JUser caller = userRepository.findById(UUID.fromString(authentication.getName()))
                .orElseThrow(() -> new NotFoundException("User not found"));

        JHost host = hostEventService.recordHost(caller, request);
        hostEventService.rejectLockedAccount(caller, host, EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to locked account",
                "This account is locked and cannot start conversations.",
                request);
        hostEventService.rejectUnverifiedAccount(caller, host, EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to unverified account",
                "Account has not been verified",
                request);
        hostEventService.rejectBannedHost(host, EventLogSeverity.MEDIUM,
                "[CONVERSATION]: Operation failed due to banned host", request);

        String title = aiService.generateTitle(input.content());
        String reply = aiService.generateReply(List.of(new Turn(Issuer.USER, input.content())));

        return transactionTemplate.execute(
                status -> save(caller, host, title, input.content(), reply, request));
    }

    private ConversationMessage save(JUser caller, JHost host, String title, String prompt, String reply,
            HttpServletRequest request) {
        JConversation conversation = conversationRepository.saveAndFlush(JConversation.builder()
                .user(caller)
                .title(title)
                .build());

        conversationMessageRepository.saveAndFlush(JConversationMessage.builder()
                .conversation(conversation)
                .content(prompt)
                .build());

        JConversationMessage answer = conversationMessageRepository.saveAndFlush(JConversationMessage.builder()
                .conversation(conversation)
                .issuer(MessageIssuer.AGENT)
                .content(reply)
                .build());

        hostEventService.logEvent(host, EventLogSeverity.INFO,
                "[CONVERSATION]: Conversation " + conversation.getId() + " started", request);

        return conversationMessageMapper.toDomain(answer);
    }
}
