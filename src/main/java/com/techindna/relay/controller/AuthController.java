package com.techindna.relay.controller;

import com.techindna.relay.controller.dto.ChangeEmailInput;
import com.techindna.relay.controller.dto.ChangePasswordInput;
import com.techindna.relay.controller.dto.LoginInput;
import com.techindna.relay.controller.dto.MessageBody;
import com.techindna.relay.controller.dto.RegisterInput;
import com.techindna.relay.controller.dto.UnlockAccountInput;
import com.techindna.relay.controller.dto.VerifyRegistrationResponse;
import com.techindna.relay.service.auth.ChangeEmailService;
import com.techindna.relay.service.auth.ChangePasswordService;
import com.techindna.relay.service.auth.LoginService;
import com.techindna.relay.service.auth.RegistrationService;
import com.techindna.relay.service.auth.ResendVerificationService;
import com.techindna.relay.service.auth.UnlockAccountService;
import com.techindna.relay.service.auth.VerificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.ModelAndView;

@RestController
@RequiredArgsConstructor
@RequestMapping("/auth")
public class AuthController {

    private final RegistrationService registrationService;
    private final LoginService loginService;
    private final VerificationService verificationService;
    private final ChangePasswordService changePasswordService;
    private final ChangeEmailService changeEmailService;
    private final UnlockAccountService unlockAccountService;
    private final ResendVerificationService resendVerificationService;

    @PostMapping(value = "/register", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageBody register(@RequestBody RegisterInput input, HttpServletRequest request) {
        return registrationService.register(input, request);
    }

    @PostMapping(value = "/login", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageBody login(@RequestBody LoginInput input, HttpServletRequest request) {
        return loginService.login(input, request);
    }

    @PostMapping(value = "/unlock", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageBody unlock(@RequestBody UnlockAccountInput input, HttpServletRequest request) {
        return unlockAccountService.requestUnlock(input, request);
    }

    @PostMapping(value = "/resend-link", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageBody resendLink(
            @RequestParam(required = false) String email,
            @RequestParam(required = false) String type,
            HttpServletRequest request) {
        return resendVerificationService.resendLink(email, type, request);
    }

    @PostMapping(
            value = "/change-password",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public MessageBody changePassword(
            @RequestBody ChangePasswordInput input,
            Authentication authentication,
            HttpServletRequest request) {
        return changePasswordService.changePassword(input, authentication, request);
    }

    @PostMapping(
            value = "/change-email",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MessageBody changeEmail(
            @RequestBody ChangeEmailInput input,
            Authentication authentication,
            HttpServletRequest request) {
        return changeEmailService.changeEmail(input, authentication, request);
    }

    @GetMapping("/verify/{token}")
    public ModelAndView showVerificationConfirmation(
            @PathVariable String token, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "same-origin");

        return new ModelAndView(
                "auth/auth-redirection",
                Map.of("token", token, "flow", verificationService.confirmationFlow(token)));
    }

    @PostMapping(
            value = "/mfa/confirm/register/{token}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public VerifyRegistrationResponse confirmRegistration(
            @PathVariable String token, HttpServletRequest request) {
        return verificationService.confirmRegistration(token, request);
    }

    @PostMapping(value = "/mfa/confirm/login/{token}", produces = MediaType.APPLICATION_JSON_VALUE)
    public VerifyRegistrationResponse confirmLogin(
            @PathVariable String token, HttpServletRequest request) {
        return verificationService.confirmLogin(token, request);
    }

    @PostMapping(value = "/mfa/confirm/unlock/{token}", produces = MediaType.APPLICATION_JSON_VALUE)
    public MessageBody confirmUnlock(@PathVariable String token, HttpServletRequest request) {
        return verificationService.confirmUnlock(token, request);
    }

    @PostMapping(
            value = "/mfa/confirm/change-email/{token}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public MessageBody confirmEmailChange(@PathVariable String token, HttpServletRequest request) {
        return verificationService.confirmEmailChange(token, request);
    }
}
