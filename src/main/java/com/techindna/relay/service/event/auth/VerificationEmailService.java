package com.techindna.relay.service.event.auth;

import com.techindna.relay.entity.email.ClientDetails;
import com.techindna.relay.entity.email.EmailDetails;
import com.techindna.relay.entity.email.EmailTemplate;
import com.techindna.relay.entity.email.VerificationEmail;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.enums.VerificationFlow;
import com.techindna.relay.service.mail.EmailService;
import com.techindna.relay.service.redis.VerificationTokenService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class VerificationEmailService {

    private final VerificationTokenService verificationTokenService;
    private final EmailService emailService;
    private final ClientDetailsService clientDetailsService;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    public void sendRegistrationVerification(JUser user, HttpServletRequest request) {
        sendVerification(
                user,
                user.getEmail(),
                user.getCreatedAt(),
                VerificationFlow.REGISTER,
                EmailTemplate.REGISTRATION_VERIFICATION,
                "Verify your account",
                request);
    }

    public void sendLoginVerification(JUser user, HttpServletRequest request) {
        sendVerification(
                user,
                user.getEmail(),
                Instant.now(),
                VerificationFlow.LOGIN,
                EmailTemplate.LOGIN_VERIFICATION,
                "Sign in to your account",
                request);
    }

    public void sendUnlockAccountVerification(JUser user, HttpServletRequest request) {
        sendVerification(
                user,
                user.getEmail(),
                Instant.now(),
                VerificationFlow.UNLOCK_ACCOUNT,
                EmailTemplate.UNLOCK_ACCOUNT_VERIFICATION,
                "Unlock your account",
                request);
    }

    public void sendChangeEmailVerification(
            JUser user, String newEmail, HttpServletRequest request) {
        sendVerification(
                user,
                newEmail,
                Instant.now(),
                VerificationFlow.CHANGE_EMAIL,
                EmailTemplate.CHANGE_EMAIL_VERIFICATION,
                "Confirm your new email address",
                request);
    }

    public void resendVerification(JUser user, VerificationFlow flow, HttpServletRequest request) {
        switch (flow) {
            case REGISTER -> sendRegistrationVerification(user, request);
            case LOGIN -> sendLoginVerification(user, request);
            case UNLOCK_ACCOUNT -> sendUnlockAccountVerification(user, request);
            case CHANGE_EMAIL ->
                    sendChangeEmailVerification(
                            user, verificationTokenService.findPendingEmail(user.getId()), request);
            case CHANGE_PASSWORD ->
                    throw new IllegalStateException("Unsupported verification flow: " + flow);
        }
    }

    private void sendVerification(
            JUser user,
            String recipient,
            Instant time,
            VerificationFlow flow,
            EmailTemplate template,
            String subject,
            HttpServletRequest request) {
        ClientDetails client = clientDetailsService.clientDetails(request);
        String link = frontendUrl.replaceAll("/+$", "") + "/verify/" + linkSegment(flow) + "/";
        String token =
                flow == VerificationFlow.CHANGE_EMAIL
                        ? verificationTokenService.createForEmailChange(user.getId(), recipient)
                        : verificationTokenService.createForUser(user.getId(), flow);
        VerificationEmail model =
                new VerificationEmail(
                        user.getFirstName(),
                        user.getLastName(),
                        user.getUsername(),
                        recipient,
                        DateTimeFormatter.ISO_INSTANT.format(time.truncatedTo(ChronoUnit.SECONDS)),
                        link + token,
                        client);

        try {
            emailService.sendMail(new EmailDetails(template, recipient, subject, model));
        } catch (RuntimeException e) {
            try {
                verificationTokenService.delete(user.getId(), flow, token);
            } catch (RuntimeException deleteFailure) {
                e.addSuppressed(deleteFailure);
            }
            throw e;
        }
    }

    private static String linkSegment(VerificationFlow flow) {
        return switch (flow) {
            case REGISTER -> "register";
            case LOGIN -> "login";
            case UNLOCK_ACCOUNT -> "unlock-account";
            case CHANGE_EMAIL -> "change-email";
            case CHANGE_PASSWORD ->
                    throw new IllegalStateException("Unsupported verification flow: " + flow);
        };
    }
}
