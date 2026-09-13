package com.cead.gmail.application;

import com.cead.platform.domain.user.UserId;

/** {@code accountEmail == null} is only valid when the caller has exactly one connected Gmail account. */
public record GetEmailCommand(UserId userId, String accountEmail, String messageId) {}
