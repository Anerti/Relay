package com.techindna.relay.service.auth;

import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.controller.dto.UnlockAccountInput;
import com.techindna.relay.entity.enums.EventLogSeverity;
import com.techindna.relay.entity.enums.UserStatus;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.repository.UserRepository;
import com.techindna.relay.repository.model.JHost;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.event.HostEventService;
import com.techindna.relay.service.event.auth.VerificationEmailService;
import com.techindna.relay.validator.AuthValidator;
import com.techindna.relay.validator.DataValidator;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UnlockAccountService {

    private static final String ACCOUNT_NOT_LOCKED_MESSAGE = "Account not locked";

    private final AuthValidator authValidator;
    private final DataValidator dataValidator;
    private final UserRepository userRepository;
    private final HostEventService hostEventService;
    private final VerificationEmailService verificationEmailService;

    @Transactional(noRollbackFor = ForbiddenException.class)
    public MessageBody requestUnlock(UnlockAccountInput input, HttpServletRequest request) {
        String normalizedEmail = dataValidator.normalizeEmail(input.email());
        authValidator.validateEmail(normalizedEmail);

        JUser user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            throw new ForbiddenException(ACCOUNT_NOT_LOCKED_MESSAGE);
        }

        JHost host = hostEventService.recordHost(user, request);

        hostEventService.rejectBannedHost(
                host, EventLogSeverity.MEDIUM, "[UNLOCK FAILED]: host banned", request);

        if (user.getStatus() != UserStatus.LOCKED) {
            hostEventService.logEvent(
                    host, EventLogSeverity.MEDIUM, "[UNLOCK FAILED]: account not locked", request);
            throw new ForbiddenException(ACCOUNT_NOT_LOCKED_MESSAGE);
        }

        hostEventService.logEvent(
                host, EventLogSeverity.INFO, "[UNLOCK]: Verification link requested", request);

        verificationEmailService.sendUnlockAccountVerification(user, request);

        return new MessageBody(
                "A verification link has been sent to your email to unlock your account");
    }
}
