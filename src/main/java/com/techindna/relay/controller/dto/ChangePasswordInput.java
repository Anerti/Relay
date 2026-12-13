package com.techindna.relay.controller.dto;

public record ChangePasswordInput(
        String oldPassword, String newPassword, String confirmNewPassword) {}
