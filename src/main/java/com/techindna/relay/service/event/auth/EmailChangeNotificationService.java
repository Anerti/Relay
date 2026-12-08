package com.techindna.relay.service.event.auth;

import com.techindna.relay.entity.email.EmailChangeEmail;
import com.techindna.relay.entity.email.EmailDetails;
import com.techindna.relay.entity.email.EmailTemplate;
import com.techindna.relay.exception.http.InternalServerErrorException;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.service.mail.EmailService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EmailChangeNotificationService {

    private final EmailService emailService;
    private final ClientDetailsService clientDetailsService;

    public void sendEmailChangeNotification(
            JUser user, String oldEmail, HttpServletRequest request) {
        EmailChangeEmail model =
                new EmailChangeEmail(
                        user.getFirstName(),
                        user.getEmail(),
                        DateTimeFormatter.ISO_INSTANT.format(
                                Instant.now().truncatedTo(ChronoUnit.SECONDS)),
                        clientDetailsService.clientDetails(request));

        try {
            emailService.sendMail(
                    new EmailDetails(
                            EmailTemplate.EMAIL_CHANGE_NOTIFICATION,
                            oldEmail,
                            "Your email address was changed",
                            model));
        } catch (MailException e) {
            throw new InternalServerErrorException(
                    "Failed to send email-change notification email", e);
        }
    }
}
