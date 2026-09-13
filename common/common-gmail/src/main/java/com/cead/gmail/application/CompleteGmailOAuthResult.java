package com.cead.gmail.application;

import com.cead.platform.domain.user.UserId;

public record CompleteGmailOAuthResult(UserId userId, String connectedEmail) {}
