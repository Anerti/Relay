package com.techindna.relay.entity.email;

public record AccountLockedEmail(String firstName, String time, ClientDetails client) {}
