package com.techindna.relay.service.mapper;

import com.techindna.relay.controller.dto.Meta;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.ConversationMessage;
import com.techindna.relay.repository.model.JConversationMessage;
import java.util.List;
import org.springframework.data.domain.Page;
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

    public PageResponse<ConversationMessage> toPageResponse(
            Page<JConversationMessage> messages, int page, int size) {
        List<ConversationMessage> data =
                messages.getContent().stream().map(this::toDomain).toList();

        return new PageResponse<>(
                data.isEmpty() ? null : data, new Meta(page, size, messages.getTotalElements()));
    }
}
