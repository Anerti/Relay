package com.techindna.relay.service.auth;

import com.techindna.relay.controller.dto.LoginInput;
import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.HostStatus;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.UnauthorizedException;
import com.techindna.relay.repository.HostRepository;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.event.auth.AccountLockedNotificationService;
import com.techindna.relay.service.event.auth.VerificationEmailService;
import com.techindna.relay.service.redis.LoginAttemptService;
import com.techindna.relay.validator.AuthValidator;
import com.techindna.relay.validator.DataValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LoginService {

    private static final String INVALID_CREDENTIALS_MESSAGE =
            "Invalid credentials. %d attempt(s) left";
    private static final String ACCOUNT_LOCKED_MESSAGE =
            "This account has been locked after too many unsuccessful sign-in attempts.";
    private static final String ACCOUNT_NOT_VERIFIED_MESSAGE =
            "Verify your email address before signing in.";

    private static final int MAX_ATTEMPTS = 5;

    private final AuthValidator authValidator;
    private final LoginAttemptService loginAttemptService;
    private final DataValidator dataValidator;
    private final UserRepository userRepository;
    private final HostRepository hostRepository;
    private final PasswordEncoder passwordEncoder;
    private final HostEventService hostEventService;
    private final VerificationEmailService verificationEmailService;
    private final AccountLockedNotificationService accountLockedNotificationService;

    @Transactional(noRollbackFor = {ForbiddenException.class, UnauthorizedException.class})
    public MessageBody login(LoginInput input, HttpServletRequest request) {
        authValidator.validateLogin(input);

        String username = dataValidator.normalizeUsername(input.username());
        String email = dataValidator.normalizeEmail(input.email());

        JUser user =
                (username != null && !username.isBlank()
                                ? userRepository.findByUsername(username)
                                : userRepository.findByEmail(email))
                        .orElse(null);

        if (user == null) {
            passwordEncoder.encode(input.password());
            throw new UnauthorizedException(
                    String.format(INVALID_CREDENTIALS_MESSAGE, MAX_ATTEMPTS));
        }

        JHost host = hostEventService.recordHost(user, request);

        hostEventService.rejectLockedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[LOGIN FAILED]: account locked",
                ACCOUNT_LOCKED_MESSAGE,
                request);
        hostEventService.rejectBannedHost(
                host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: host banned", request);

        long attempts = loginAttemptService.recordFailure(user.getId());
        if (attempts > MAX_ATTEMPTS) {
            user.setStatus(UserStatus.LOCKED);
            userRepository.save(user);
            hostEventService.logEvent(
                    host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: account locked", request);
            throw new ForbiddenException(ACCOUNT_LOCKED_MESSAGE);
        }

        if (passwordEncoder.matches(input.password(), user.getPassword())) {
            return handleSuccessfulLogin(user, host, request);
        }
        throw handleBruteForce(user, host, attempts, request);
    }

    private MessageBody handleSuccessfulLogin(JUser user, JHost host, HttpServletRequest request) {
        loginAttemptService.clear(user.getId());
        hostEventService.rejectUnverifiedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[LOGIN FAILED]: account not verified",
                ACCOUNT_NOT_VERIFIED_MESSAGE,
                request);

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[LOGIN]: Verification link requested", request);
        verificationEmailService.sendLoginVerification(user, request);
        return new MessageBody("A verification link has been sent to your email");
    }

    private RuntimeException handleBruteForce(
            JUser user, JHost host, long attempts, HttpServletRequest request) {
        hostEventService.logEvent(
                host, EventLogSeverity.MEDIUM, "[LOGIN FAILED]: invalid credentials", request);

        if (attempts < MAX_ATTEMPTS) {
            return new UnauthorizedException(
                    String.format(INVALID_CREDENTIALS_MESSAGE, MAX_ATTEMPTS - attempts));
        }

        user.setStatus(UserStatus.LOCKED);
        userRepository.save(user);
        hostEventService.logEvent(
                host,
                EventLogSeverity.HIGH,
                "[LOGIN FAILED]: account locked after too many failed attempts",
                request);

        host.setStatus(HostStatus.BANNED);
        host.setUpdatedAt(Instant.now());
        hostRepository.save(host);
        hostEventService.logEvent(
                host,
                EventLogSeverity.HIGH,
                "[HOST]: Host "
                        + host.getIpAddress().getHostAddress()
                        + " banned after too many failed sign-in attempts",
                request);

        accountLockedNotificationService.sendAccountLockedNotification(user, request);
        return new ForbiddenException(ACCOUNT_LOCKED_MESSAGE);
    }
}
