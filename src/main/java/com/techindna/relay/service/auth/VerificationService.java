package com.techindna.relay.service.auth;

import com.techindna.relay.config.ClientDataConfig;
import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.controller.dto.VerifyRegistrationResponse;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.exception.http.ConflictException;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.UnauthorizedException;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.security.jwt.JwtTokenProvider;
import com.techindna.relay.service.enums.VerificationFlow;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.event.auth.EmailChangeNotificationService;
import com.techindna.relay.service.mapper.UserMapper;
import com.techindna.relay.service.redis.LoginAttemptService;
import com.techindna.relay.service.redis.VerificationTokenService;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VerificationService {

    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);
    private static final String INVALID_TOKEN_MESSAGE = "Invalid or expired token";
    private static final String ACCOUNT_LOCKED_MESSAGE =
            "Account is locked. Please request account access restoration to continue.";
    private static final String ACCOUNT_NOT_VERIFIED_MESSAGE =
            "Verify your email address before signing in.";
    private static final String ACCOUNT_NOT_LOCKED_MESSAGE = "Account not locked";
    private static final String SQL_STATE_VIOLATION = "23505";

    private final VerificationTokenService verificationTokenService;
    private final LoginAttemptService loginAttemptService;
    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final HostEventService hostEventService;
    private final JwtTokenProvider jwtTokenProvider;
    private final ClientDataConfig clientDataConfig;
    private final EmailChangeNotificationService emailChangeNotificationService;

    public String confirmationFlow(String token) {
        try {
            return switch (verificationTokenService.findFlow(token)) {
                case LOGIN -> "login";
                case UNLOCK_ACCOUNT -> "unlock";
                case CHANGE_EMAIL -> "change-email";
                case null, default -> "register";
            };
        } catch (DataAccessException e) {
            log.warn("Could not read the verification token flow, defaulting to registration", e);
            return "register";
        }
    }

    @Transactional
    public VerifyRegistrationResponse confirmRegistration(
            String token, HttpServletRequest request) {
        UUID userId = verificationTokenService.consume(token, VerificationFlow.REGISTER);
        if (userId == null) {
            throw new UnauthorizedException(INVALID_TOKEN_MESSAGE);
        }

        JUser user =
                userRepository
                        .findById(userId)
                        .orElseThrow(() -> new UnauthorizedException(INVALID_TOKEN_MESSAGE));

        user.setVerified(true);
        user = userRepository.saveAndFlush(user);

        JHost host = hostEventService.recordHost(user, request);
        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[REGISTRATION]: Account verified", request);

        String jwt =
                jwtTokenProvider.generateToken(
                        user.getId().toString(),
                        user.getRole().name(),
                        clientDataConfig.ipAddress(request));

        return new VerifyRegistrationResponse(jwt, userMapper.toDomain(user));
    }

    @Transactional(noRollbackFor = {ForbiddenException.class, UnauthorizedException.class})
    public VerifyRegistrationResponse confirmLogin(String token, HttpServletRequest request) {
        UUID userId = verificationTokenService.consume(token, VerificationFlow.LOGIN);
        if (userId == null) {
            throw new UnauthorizedException(INVALID_TOKEN_MESSAGE);
        }

        JUser user =
                userRepository
                        .findById(userId)
                        .orElseThrow(() -> new UnauthorizedException(INVALID_TOKEN_MESSAGE));

        JHost host = hostEventService.recordHost(user, request);

        hostEventService.rejectLockedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[LOGIN FAILED]: account locked",
                ACCOUNT_LOCKED_MESSAGE,
                request);
        hostEventService.rejectUnverifiedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[LOGIN FAILED]: account not verified",
                ACCOUNT_NOT_VERIFIED_MESSAGE,
                request);
        hostEventService.rejectBannedHost(
                host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: host banned", request);

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[LOGIN]: Account signed in", request);

        String jwt =
                jwtTokenProvider.generateToken(
                        user.getId().toString(),
                        user.getRole().name(),
                        clientDataConfig.ipAddress(request));

        return new VerifyRegistrationResponse(jwt, userMapper.toDomain(user));
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public MessageBody confirmUnlock(String token, HttpServletRequest request) {
        UUID userId = verificationTokenService.consume(token, VerificationFlow.UNLOCK_ACCOUNT);
        if (userId == null) {
            throw new UnauthorizedException(INVALID_TOKEN_MESSAGE);
        }

        JUser user =
                userRepository
                        .findById(userId)
                        .orElseThrow(() -> new UnauthorizedException(INVALID_TOKEN_MESSAGE));

        JHost host = hostEventService.recordHost(user, request);

        hostEventService.rejectBannedHost(
                host, EventLogSeverity.MEDIUM, "[UNLOCK FAILED]: host banned", request);

        if (user.getStatus() != UserStatus.LOCKED) {
            hostEventService.logEvent(
                    host, EventLogSeverity.MEDIUM, "[UNLOCK FAILED]: account not locked", request);
            throw new ForbiddenException(ACCOUNT_NOT_LOCKED_MESSAGE);
        }

        user.setStatus(UserStatus.ACTIVE);
        userRepository.saveAndFlush(user);
        loginAttemptService.clear(user.getId());
        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[UNLOCK]: Account unlocked", request);

        return new MessageBody("Account unlocked successfully");
    }

    @Transactional(noRollbackFor = ForbiddenException.class)
    public MessageBody confirmEmailChange(String token, HttpServletRequest request) {
        UUID userId = verificationTokenService.consume(token, VerificationFlow.CHANGE_EMAIL);
        String newEmail = verificationTokenService.consumeNewEmail(token);
        if (userId == null || newEmail == null) {
            throw new UnauthorizedException(INVALID_TOKEN_MESSAGE);
        }

        JUser user =
                userRepository
                        .findById(userId)
                        .orElseThrow(() -> new UnauthorizedException(INVALID_TOKEN_MESSAGE));

        JHost host = hostEventService.recordHost(user, request);

        hostEventService.rejectLockedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[EMAIL]: Operation failed due to locked account",
                "This account is locked and cannot change its email address.",
                request);
        hostEventService.rejectBannedHost(
                host,
                EventLogSeverity.MEDIUM,
                "[EMAIL]: Operation failed due to banned host",
                request);

        String oldEmail = user.getEmail();
        user.setEmail(newEmail);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (e.getRootCause() instanceof SQLException sqlEx
                    && SQL_STATE_VIOLATION.equals(sqlEx.getSQLState())) {
                throw new ConflictException("This email address is already in use");
            }
            throw e;
        }

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[EMAIL]: Email address changed", request);

        emailChangeNotificationService.sendEmailChangeNotification(user, oldEmail, request);

        return new MessageBody("Email address changed successfully");
    }
}
