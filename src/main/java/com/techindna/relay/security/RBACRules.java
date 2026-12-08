package com.techindna.relay.security;

import com.techindna.relay.entity.enums.UserRole;
import com.techindna.relay.exception.http.ForbiddenException;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

public final class RBACRules {

    private static final String ROLE_PREFIX = "ROLE_";

    public static UserRole roleOf(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(Objects::nonNull)
                .filter(authority -> authority.startsWith(ROLE_PREFIX))
                .map(authority -> authority.substring(ROLE_PREFIX.length()))
                .flatMap(role ->
                        Arrays.stream(UserRole.values()).filter(value -> value.name().equals(role)))
                .findFirst()
                .orElseThrow(() ->
                        new ForbiddenException("Insufficient privileges to access this resource"));
    }

    private static boolean canAccess(
            UserRole requesterRole, UUID requesterId, UserRole ownerRole, UUID ownerId) {
        return requesterRole == UserRole.SUPERUSER
                ? ownerRole != UserRole.SUPERUSER || requesterId.equals(ownerId)
                : requesterRole == UserRole.GUEST && requesterId.equals(ownerId);
    }

    public static void authorize(
            UserRole requesterRole, UUID requesterId, UserRole ownerRole, UUID ownerId) {
        if (!canAccess(requesterRole, requesterId, ownerRole, ownerId)) {
            throw new ForbiddenException("Cannot access this resource.");
        }
    }

    public static void requireOwner(UUID requesterId, UUID ownerId) {
        if (!requesterId.equals(ownerId)) {
            throw new ForbiddenException("Cannot access this resource.");
        }
    }
}
