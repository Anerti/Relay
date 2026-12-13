package com.techindna.relay.service.dto;

import com.techindna.relay.service.enums.Issuer;

public record Turn(Issuer issuer, String content) {}
