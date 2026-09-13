package com.cead.gmail.application;

import com.cead.platform.domain.user.UserId;

/** {@code accountEmail == null} means "every connected account." */
public record ListEmailsCommand(UserId userId, String accountEmail, Boolean unread, int limit) {}
