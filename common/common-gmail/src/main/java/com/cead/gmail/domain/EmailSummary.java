package com.cead.gmail.domain;

import java.time.Instant;
import java.util.List;

/** Metadata-only view of one Gmail message - no body. {@code account} is the connected Gmail address, never a secret. */
public record EmailSummary(
        String id,
        String threadId,
        String account,
        String sender,
        List<String> recipients,
        String subject,
        Instant date,
        boolean unread,
        String snippet) {}
