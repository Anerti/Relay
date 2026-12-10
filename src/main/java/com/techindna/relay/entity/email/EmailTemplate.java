package com.techindna.relay.entity.email;

public enum EmailTemplate {
    REGISTRATION_VERIFICATION("mail/registration-verification"),
    LOGIN_VERIFICATION("mail/login-verification"),
    UNLOCK_ACCOUNT_VERIFICATION("mail/unlock-account-verification"),
    ACCOUNT_DELETION_NOTIFICATION("mail/account-deletion-notification"),
    PASSWORD_CHANGE_NOTIFICATION("mail/password-change-notification"),
    CHANGE_EMAIL_VERIFICATION("mail/change-email-verification"),
    EMAIL_CHANGE_NOTIFICATION("mail/email-change-notification"),
    ACCOUNT_LOCKED_NOTIFICATION("mail/account-locked-notification");

    private final String view;

    EmailTemplate(String view) {
        this.view = view;
    }

    public String view() {
        return view;
    }
}
