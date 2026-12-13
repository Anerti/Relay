package com.techindna.relay.service.dto;

import com.techindna.relay.repository.model.JUser;

public record AuthorizedAccount(JUser caller, JUser user) {}
