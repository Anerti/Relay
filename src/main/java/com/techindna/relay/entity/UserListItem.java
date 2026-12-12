package com.techindna.relay.entity;

import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.entity.enums.UserStatus;
import java.time.Instant;
import java.util.UUID;

public record UserListItem(
        UUID id,
        String username,
        String firstName,
        String lastName,
        UserRole role,
        UserStatus userStatus,
        Instant createdAt,
        Instant updatedAt) {}
