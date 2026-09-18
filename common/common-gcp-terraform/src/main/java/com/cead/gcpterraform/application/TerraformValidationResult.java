package com.cead.gcpterraform.application;

import java.util.List;

public record TerraformValidationResult(TerraformValidationStatus status, List<String> errors, List<String> warnings, boolean canDeliverToUser) {}
