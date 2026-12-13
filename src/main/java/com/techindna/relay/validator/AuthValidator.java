package com.techindna.relay.validator;

import com.techindna.relay.controller.dto.ChangeEmailInput;
import com.techindna.relay.controller.dto.ChangePasswordInput;
import com.techindna.relay.controller.dto.LoginInput;
import com.techindna.relay.controller.dto.RegisterInput;
import com.techindna.relay.exception.http.UnprocessableContentException;
import com.techindna.relay.service.enums.VerificationFlow;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AuthValidator {

    private final DataValidator dataValidator;

    public void validateRegistration(RegisterInput input) {
        String username = dataValidator.normalizeUsername(input.username());
        dataValidator.checkNullData("username", username);
        dataValidator.checkStringLength("username", username, 50);
        dataValidator.validateUsername(username);

        dataValidator.checkPasswordSecurityLevel("password", input.password(), "Password");
        dataValidator.checkNullData("confirmPassword", input.confirmPassword());
        if (!input.password().equals(input.confirmPassword())) {
            throw new UnprocessableContentException("Passwords do not match");
        }

        String firstName = dataValidator.normalizeName(input.firstName());
        dataValidator.checkNullData("firstName", firstName);
        dataValidator.checkStringLength("firstName", firstName, 100);
        dataValidator.validateName("firstName", firstName);

        String lastName = dataValidator.normalizeName(input.lastName());
        dataValidator.checkNullData("lastName", lastName);
        dataValidator.checkStringLength("lastName", lastName, 100);
        dataValidator.validateName("lastName", lastName);

        String email = dataValidator.normalizeEmail(input.email());
        dataValidator.checkNullData("email", email);
        dataValidator.checkStringLength("email", email, 100);
        dataValidator.validateEmail(email);
    }

    public void validateLogin(LoginInput input) {
        String username = dataValidator.normalizeUsername(input.username());
        String email = dataValidator.normalizeEmail(input.email());

        boolean usernameProvided = username != null && !username.isBlank();
        boolean emailProvided = email != null && !email.isBlank();

        if (!usernameProvided && !emailProvided) {
            throw new UnprocessableContentException(
                    "Username or email is required and cannot be blank");
        }

        if (usernameProvided && emailProvided) {
            throw new UnprocessableContentException("Provide either username or email, not both");
        }

        if (usernameProvided) {
            dataValidator.validateUsername(username);
        }

        if (emailProvided) {
            dataValidator.checkStringLength("email", email, 100);
            dataValidator.validateEmail(email);
        }

        dataValidator.checkNullData("password", input.password());
    }

    public void validateEmail(String email) {
        dataValidator.checkNullData("email", email);
        dataValidator.checkStringLength("email", email, 100);
        dataValidator.validateEmail(email);
    }

    public VerificationFlow validateResendLink(String email, String type) {
        validateEmail(email);
        String normalizedType = type == null ? "" : type.trim();
        if (normalizedType.isEmpty()) {
            return VerificationFlow.REGISTER;
        }
        return switch (normalizedType.toLowerCase(Locale.ROOT)) {
            case "login" -> VerificationFlow.LOGIN;
            case "unlock-account" -> VerificationFlow.UNLOCK_ACCOUNT;
            case "change-email" -> VerificationFlow.CHANGE_EMAIL;
            case "change-password" -> VerificationFlow.CHANGE_PASSWORD;
            default -> throw new UnprocessableContentException("Unknown flow value");
        };
    }

    public String validateChangeEmail(ChangeEmailInput input) {
        String newEmail = dataValidator.normalizeEmail(input.newEmail());
        dataValidator.checkNullData("newEmail", newEmail);
        dataValidator.checkStringLength("newEmail", newEmail, 100);
        dataValidator.validateEmail(newEmail);

        dataValidator.checkNullData("password", input.password());
        dataValidator.checkStringLength("password", input.password(), 255);
        return newEmail;
    }

    public void validateChangePassword(ChangePasswordInput input) {
        dataValidator.checkNullData("oldPassword", input.oldPassword());
        dataValidator.checkStringLength("oldPassword", input.oldPassword(), 255);

        dataValidator.checkPasswordSecurityLevel(
                "newPassword", input.newPassword(), "New password");
        dataValidator.checkNullData("confirmNewPassword", input.confirmNewPassword());
        if (!input.newPassword().equals(input.confirmNewPassword())) {
            throw new UnprocessableContentException("Passwords do not match");
        }

        if (input.newPassword().equals(input.oldPassword())) {
            throw new UnprocessableContentException("Cannot use this password");
        }
    }
}
