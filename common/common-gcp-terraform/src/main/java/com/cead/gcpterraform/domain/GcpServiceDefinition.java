package com.cead.gcpterraform.domain;

import java.util.List;

/**
 * One catalog-supported GCP service/resource type. {@code terraformResourceTypes} lists the exact
 * Terraform resource block type(s) {@code validate_generated_terraform} expects to find for this
 * service (e.g. {@code "google_storage_bucket"}) - used for the structural cross-check, not
 * guessed at validation time.
 */
public record GcpServiceDefinition(
        String id,
        String category,
        String label,
        String description,
        List<String> terraformResourceTypes,
        List<RequirementField> requirements) {}
