package com.techindna.relay.service.auth;

import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.enums.VerificationFlow;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.event.auth.VerificationEmailService;
import com.techindna.relay.service.redis.VerificationTokenService;
import com.techindna.relay.validator.AuthValidator;
import com.techindna.relay.validator.DataValidator;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ResendVerificationService {

    private static final String NO_PENDING_MESSAGE = "No pending verification found for this email";
    private static final String EMAIL_MESSAGE = "A verification link has been sent to your email";
    private static final String UNLOCK_MESSAGE =
            "A verification link has been sent to your email to unlock your account";
    private static final String NEW_EMAIL_MESSAGE =
            "A verification link has been sent to your new email address";

    private final AuthValidator authValidator;
    private final DataValidator dataValidator;
    private final UserRepository userRepository;
    private final HostEventService hostEventService;
    private final VerificationTokenService verificationTokenService;
    private final VerificationEmailService verificationEmailService;

    @Transactional(noRollbackFor = ForbiddenException.class)
    public MessageBody resendLink(String email, String type, HttpServletRequest request) {
        String normalizedEmail = dataValidator.normalizeEmail(email);
        VerificationFlow flow = authValidator.validateResendLink(normalizedEmail, type);

        JUser user =
                userRepository
                        .findByEmail(normalizedEmail)
                        .orElseThrow(() -> new ForbiddenException(NO_PENDING_MESSAGE));

        JHost host = hostEventService.recordHost(user, request);
        hostEventService.rejectBannedHost(
                host, EventLogSeverity.MEDIUM, "[RESEND FAILED]: host banned", request);

        if (!hasPendingVerification(user, flow)) {
            hostEventService.logEvent(
                    host,
                    EventLogSeverity.MEDIUM,
                    "[RESEND FAILED]: no pending verification",
                    request);
            throw new ForbiddenException(NO_PENDING_MESSAGE);
        }

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[RESEND]: Verification link requested", request);

        verificationEmailService.resendVerification(user, flow, request);
        return new MessageBody(
                switch (flow) {
                    case UNLOCK_ACCOUNT -> UNLOCK_MESSAGE;
                    case CHANGE_EMAIL -> NEW_EMAIL_MESSAGE;
                    case REGISTER, LOGIN, CHANGE_PASSWORD -> EMAIL_MESSAGE;
                });
    }

    private boolean hasPendingVerification(JUser user, VerificationFlow flow) {
        return switch (flow) {
            case REGISTER -> !Boolean.TRUE.equals(user.getVerified());
            case LOGIN -> verificationTokenService.hasPending(user.getId(), flow);
            case UNLOCK_ACCOUNT -> user.getStatus() == UserStatus.LOCKED;
            case CHANGE_EMAIL -> verificationTokenService.findPendingEmail(user.getId()) != null;
            case CHANGE_PASSWORD -> false;
        };
    }
}
