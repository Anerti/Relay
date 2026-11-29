package com.techindna.relay.entity;

import com.techindna.relay.entity.enums.HostStatus;
import java.time.Instant;
import java.util.UUID;

public record HostDetails(
        UUID id,
        String ipAddress,
        HostStatus status,
        Instant lastSeenAt,
        Instant updatedAt,
        String continent,
        String countryCode,
        String country,
        String city,
        String timezone,
        Double latitude,
        Double longitude,
        Integer accuracyRadius,
        Long autonomousSystemNumber,
        String autonomousSystemOrganization
) {}
