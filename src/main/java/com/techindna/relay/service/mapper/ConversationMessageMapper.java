package com.techindna.relay.service.mapper;

import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.repository.model.JConversationMessage;
import org.springframework.stereotype.Component;

@Component
public class ConversationMessageMapper {

    public ConversationMessage toDomain(JConversationMessage message) {
        return new ConversationMessage(
                message.getId(),
                message.getConversation() == null ? null : message.getConversation().getId(),
                message.getIssuer(),
                message.getContent(),
                message.getCreatedAt(),
                message.getUpdatedAt());
    }
}
