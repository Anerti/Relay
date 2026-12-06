package com.techindna.relay.entity.email;

public record EmailChangeEmail(
        String firstName,
        String newEmail,
        String time,
        ClientDetails client) {}
