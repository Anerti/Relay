package com.techindna.relay.controller.dto;

public record RegisterInput(
        String username,
        String password,
        String confirmPassword,
        String firstName,
        String lastName,
        String email) {}
