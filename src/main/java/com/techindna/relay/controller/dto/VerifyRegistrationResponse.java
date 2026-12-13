package com.techindna.relay.controller.dto;

import com.techindna.relay.entity.User;

public record VerifyRegistrationResponse(String token, User user) {}
