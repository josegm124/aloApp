package com.cead.prospect.domain.execution;

/** Which system a stage talked to. {@code LOCAL} means no network call was involved. */
public enum Provider {
    MAILCHIMP,
    LUSHA,
    LOCAL
}
