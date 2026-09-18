package com.cead.gcpterraform.domain;

import java.util.List;

/**
 * One catalog requirement - metadata for the LLM to compose a good question or explanation, never
 * text pre-written for the end user (the spec's own explicit rule: this is data for the LLM to
 * reinterpret, not a canned message).
 */
public record RequirementField(
        String id,
        String label,
        String reason,
        String expectedType,
        String example,
        List<String> whereToFindIt,
        RequirementClassification classification) {}
