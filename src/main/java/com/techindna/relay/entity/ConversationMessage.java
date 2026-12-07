package com.techindna.relay.entity;

import com.techindna.relay.entity.enums.MessageIssuer;
import java.time.Instant;
import java.util.UUID;

public record ConversationMessage(
        UUID id,
        UUID conversationId,
        MessageIssuer issuer,
        String content,
        Instant createdAt,
        Instant updatedAt
) {}
