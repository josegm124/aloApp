package com.cead.platform.api.dto;

/**
 * Minimal, self-contained error shape for this service. Deliberately not common-core's
 * {@code ApiErrorResponse}/{@code ErrorCode} (that taxonomy is Mailchimp/Lusha-flavored) and not
 * yet reconciled with a SaaS-wide error taxonomy - which codes belong in a shared taxonomy vs. a
 * platform-only one is an open question (see EPCC_PLAN.md's MCP-contracts gap), out of scope here.
 */
public record PlatformErrorResponse(String code, String message) {}
