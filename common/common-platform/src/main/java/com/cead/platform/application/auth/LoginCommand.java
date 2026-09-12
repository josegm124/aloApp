package com.cead.platform.application.auth;

public record LoginCommand(String email, String rawPassword) {}
