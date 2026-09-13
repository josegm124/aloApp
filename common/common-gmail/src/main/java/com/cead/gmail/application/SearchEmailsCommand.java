package com.cead.gmail.application;

import com.cead.platform.domain.user.UserId;

/** {@code accountEmail == null} means "every connected account." All filters other than limit are optional. */
public record SearchEmailsCommand(
        UserId userId,
        String accountEmail,
        String fromDate,
        String toDate,
        Boolean unread,
        String sender,
        String recipient,
        String subject,
        String keywords,
        int limit) {}
