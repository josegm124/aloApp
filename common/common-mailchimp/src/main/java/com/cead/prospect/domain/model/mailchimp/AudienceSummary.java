package com.cead.prospect.domain.model.mailchimp;

/** A Mailchimp audience (list), as needed to target an import. */
public record AudienceSummary(String id, String name, int memberCount) {}
