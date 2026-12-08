package com.techindna.relay.service.redis;

import com.techindna.relay.service.enums.VerificationFlow;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VerificationTokenService {

    private static final Duration TOKEN_TTL = Duration.ofMinutes(15);
    private static final String KEY_PREFIX = "auth:verification:";
    private static final String PENDING_PREFIX = "auth:pending:";
    private static final String NEW_EMAIL_PREFIX = "auth:new-email:";
    private static final String VALUE_SEPARATOR = ":";

    private final StringRedisTemplate redisTemplate;

    public String createForUser(UUID userId, VerificationFlow flow) {
        revokePendingToken(userId, flow);

        String token = UUID.randomUUID().toString();
        redisTemplate
                .opsForValue()
                .set(KEY_PREFIX + token, flow.name() + VALUE_SEPARATOR + userId, TOKEN_TTL);
        redisTemplate.opsForValue().set(pendingKey(flow, userId), token, TOKEN_TTL);
        return token;
    }

    public String createForEmailChange(UUID userId, String newEmail) {
        String token = createForUser(userId, VerificationFlow.CHANGE_EMAIL);
        redisTemplate.opsForValue().set(NEW_EMAIL_PREFIX + token, newEmail, TOKEN_TTL);
        return token;
    }

    public String findPendingEmail(UUID userId) {
        String token =
                redisTemplate.opsForValue().get(pendingKey(VerificationFlow.CHANGE_EMAIL, userId));
        return token != null && Boolean.TRUE.equals(redisTemplate.hasKey(KEY_PREFIX + token))
                ? redisTemplate.opsForValue().get(NEW_EMAIL_PREFIX + token)
                : null;
    }

    public String consumeNewEmail(String token) {
        return redisTemplate.opsForValue().getAndDelete(NEW_EMAIL_PREFIX + token);
    }

    public boolean hasPending(UUID userId, VerificationFlow flow) {
        String token = redisTemplate.opsForValue().get(pendingKey(flow, userId));
        return token != null && Boolean.TRUE.equals(redisTemplate.hasKey(KEY_PREFIX + token));
    }

    public void delete(UUID userId, VerificationFlow flow, String token) {
        redisTemplate.delete(List.of(KEY_PREFIX + token, NEW_EMAIL_PREFIX + token));
        deletePendingKeyIfCurrent(userId, flow, token);
    }

    public UUID consume(String token, VerificationFlow flow) {
        String value = redisTemplate.opsForValue().getAndDelete(KEY_PREFIX + token);
        String prefix = flow.name() + VALUE_SEPARATOR;
        if (value == null || !value.startsWith(prefix)) {
            return null;
        }
        try {
            UUID userId = UUID.fromString(value.substring(prefix.length()));
            deletePendingKeyIfCurrent(userId, flow, token);
            return userId;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public VerificationFlow findFlow(String token) {
        String value = redisTemplate.opsForValue().get(KEY_PREFIX + token);
        try {
            return value != null && value.contains(VALUE_SEPARATOR)
                    ? VerificationFlow.valueOf(value.substring(0, value.indexOf(VALUE_SEPARATOR)))
                    : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void revokePendingToken(UUID userId, VerificationFlow flow) {
        String previous = redisTemplate.opsForValue().get(pendingKey(flow, userId));
        if (previous != null) {
            redisTemplate.delete(List.of(KEY_PREFIX + previous, NEW_EMAIL_PREFIX + previous));
        }
    }

    private void deletePendingKeyIfCurrent(UUID userId, VerificationFlow flow, String token) {
        String key = pendingKey(flow, userId);
        if (token.equals(redisTemplate.opsForValue().get(key))) {
            redisTemplate.delete(key);
        }
    }

    private String pendingKey(VerificationFlow flow, UUID userId) {
        return PENDING_PREFIX + flow.name() + VALUE_SEPARATOR + userId;
    }
}
