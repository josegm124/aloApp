package com.cead.gmail.domain;

import java.time.Instant;
import java.util.List;

/** Full view of one Gmail message, including body - only ever returned for an explicit get/search request, never persisted. */
public record EmailMessage(
        String id,
        String threadId,
        String account,
        String sender,
        List<String> recipients,
        String subject,
        Instant date,
        boolean unread,
        String snippet,
        String body,
        List<String> labels,
        List<Attachment> attachments) {

    public EmailSummary toSummary() {
        return new EmailSummary(id, threadId, account, sender, recipients, subject, date, unread, snippet);
    }
}
