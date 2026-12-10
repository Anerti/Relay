package com.techindna.relay.service.event.auth;

import com.techindna.relay.entity.email.AccountLockedEmail;
import com.techindna.relay.entity.email.EmailDetails;
import com.techindna.relay.entity.email.EmailTemplate;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.mail.EmailService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AccountLockedNotificationService {

    private static final Logger log =
            LoggerFactory.getLogger(AccountLockedNotificationService.class);

    private final EmailService emailService;
    private final ClientDetailsService clientDetailsService;

    public void sendAccountLockedNotification(JUser user, HttpServletRequest request) {
        AccountLockedEmail model =
                new AccountLockedEmail(
                        user.getFirstName(),
                        DateTimeFormatter.ISO_INSTANT.format(
                                Instant.now().truncatedTo(ChronoUnit.SECONDS)),
                        clientDetailsService.clientDetails(request));

        // A mail failure must not roll the lock back: the account would stay open to guessing.
        try {
            emailService.sendMail(
                    new EmailDetails(
                            EmailTemplate.ACCOUNT_LOCKED_NOTIFICATION,
                            user.getEmail(),
                            "Your account has been locked",
                            model));
        } catch (MailException e) {
            log.error(
                    "Failed to send account-locked notification email: {}",
                    e.getClass().getSimpleName());
        }
    }
}
