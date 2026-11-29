package com.techindna.relay.entity;

import com.techindna.relay.entity.enums.EventLogSeverity;
import java.time.Instant;
import java.util.UUID;

public record EventLogDetails(
        UUID id,
        HostDetails host,
        String userAgent,
        EventLogSeverity severity,
        String description,
        Instant createdAt
) {}
