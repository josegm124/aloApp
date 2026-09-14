package com.cead.platform.api.dto;

/** {@code POST /integrations/{provider}/setup} response body (Stage 4 B3). */
public record SetupSessionResponse(String setupUrl) {}
