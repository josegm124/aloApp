package com.cead.platform.application.auth;

public record RegisterUserCommand(String email, String rawPassword, String displayName) {}
