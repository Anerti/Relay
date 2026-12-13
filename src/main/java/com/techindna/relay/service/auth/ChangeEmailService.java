package com.techindna.relay.service.auth;

import com.techindna.relay.controller.dto.ChangeEmailInput;
import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.exception.http.ConflictException;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.UnauthorizedException;
import com.techindna.relay.exception.http.UnprocessableContentException;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.event.auth.VerificationEmailService;
import com.techindna.relay.validator.AuthValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChangeEmailService {

    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid credentials";

    private final AuthValidator authValidator;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final HostEventService hostEventService;
    private final VerificationEmailService verificationEmailService;

    @Transactional(noRollbackFor = {ForbiddenException.class, UnauthorizedException.class})
    public MessageBody changeEmail(
            ChangeEmailInput input, Authentication authentication, HttpServletRequest request) {
        String newEmail = authValidator.validateChangeEmail(input);

        JUser user =
                userRepository
                        .findById(UUID.fromString(authentication.getName()))
                        .orElseThrow(() -> new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE));

        JHost host = hostEventService.recordHost(user, request);

        if (!passwordEncoder.matches(input.password(), user.getPassword())) {
            hostEventService.logEvent(
                    host,
                    EventLogSeverity.MEDIUM,
                    "[EMAIL]: Operation failed due to invalid credentials",
                    request);
            throw new UnauthorizedException(INVALID_CREDENTIALS_MESSAGE);
        }

        hostEventService.rejectLockedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[EMAIL]: Operation failed due to locked account",
                "This account is locked and cannot change its email address.",
                request);
        hostEventService.rejectUnverifiedAccount(
                user,
                host,
                EventLogSeverity.MEDIUM,
                "[EMAIL]: Operation failed due to unverified account",
                "Account has not been verified",
                request);
        hostEventService.rejectBannedHost(
                host,
                EventLogSeverity.MEDIUM,
                "[EMAIL]: Operation failed due to banned host",
                request);

        if (newEmail.equals(user.getEmail())) {
            throw new UnprocessableContentException("New email must differ from the current email");
        }
        if (userRepository.findByEmail(newEmail).isPresent()) {
            throw new ConflictException("Cannot use this email");
        }

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[EMAIL]: Change requested", request);

        verificationEmailService.sendChangeEmailVerification(user, newEmail, request);

        return new MessageBody("A verification link has been sent to your new email address");
    }
}
