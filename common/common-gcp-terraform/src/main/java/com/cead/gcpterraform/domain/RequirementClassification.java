package com.cead.gcpterraform.domain;

/**
 * REQUIRED blocks generation and can never be inferred - the LLM must ask the user.
 * RECOMMENDED never blocks technically, but the LLM must explicitly ask the user whether to
 * continue without it or complete it first - never decided silently.
 * DERIVABLE is computed deterministically from already-confirmed values by a documented rule (see
 * {@code ValidateGcpInfrastructureRequestUseCase}'s own derivation registry) - never asked, never
 * improvised by the LLM.
 */
public enum RequirementClassification {
    REQUIRED,
    RECOMMENDED,
    DERIVABLE
}
