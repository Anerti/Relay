package com.techindna.relay.service.mapper;

import com.techindna.relay.controller.dto.Meta;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.entity.Conversation;
import com.techindna.relay.repository.model.JConversation;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

@Component
public class ConversationMapper {

    public Conversation toDomain(JConversation conversation) {
        return new Conversation(
                conversation.getId(),
                conversation.getTitle(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt());
    }

    public PageResponse<Conversation> toPageResponse(
            Page<JConversation> conversations, int page, int size) {
        List<Conversation> data = conversations.getContent().stream().map(this::toDomain).toList();

        return new PageResponse<>(
                data.isEmpty() ? null : data,
                new Meta(page, size, conversations.getTotalElements()));
    }
}
