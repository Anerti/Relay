package com.techindna.relay.entity;

import java.time.Instant;
import java.util.UUID;

public record Conversation(
        UUID id,
        String title,
        Instant createdAt,
        Instant updatedAt
) {}
