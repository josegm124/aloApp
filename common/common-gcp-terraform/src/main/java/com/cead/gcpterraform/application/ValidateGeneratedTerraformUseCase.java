package com.cead.gcpterraform.application;

import com.cead.gcpterraform.domain.GcpServiceCatalog;
import com.cead.gcpterraform.domain.GcpServiceDefinition;
import com.cead.gcpterraform.domain.RequirementClassification;
import com.cead.gcpterraform.domain.RequirementField;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Final gate before the LLM may hand {@code .tf} files to the user. Deliberately does NOT trust a
 * {@code checklistPassed} boolean the LLM might send - re-derives required-field completeness
 * independently from the catalog + the same confirmed values, and does its own lightweight
 * structural checks on the generated content.
 *
 * <p>This is a static/structural check, not a real HCL parser or a `terraform validate` call (no
 * new heavy dependency, no Terraform binary invocation, per the spec's own "no lo que no haga
 * falta" instruction) - it checks brace balance and the presence of each matched service's
 * expected {@code resource "<type>"} block(s), not full HCL grammar or provider-specific
 * attribute correctness. Documented as a known V1 limitation, not claimed to be more than it is.
 */
@Service
public class ValidateGeneratedTerraformUseCase {

    private final GcpServiceCatalog catalog;

    public ValidateGeneratedTerraformUseCase(GcpServiceCatalog catalog) {
        this.catalog = catalog;
    }

    public TerraformValidationResult execute(ValidateTerraformCommand command) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (command.terraformFiles().isEmpty()) {
            errors.add("No Terraform files were submitted for validation.");
            return new TerraformValidationResult(TerraformValidationStatus.INVALID, errors, warnings, false);
        }

        String combined = String.join("\n", command.terraformFiles().values());

        // Brace balance - the cheapest real signal that the content isn't malformed/truncated HCL.
        long openBraces = combined.chars().filter(c -> c == '{').count();
        long closeBraces = combined.chars().filter(c -> c == '}').count();
        if (openBraces != closeBraces) {
            errors.add("Unbalanced braces across the submitted Terraform files (" + openBraces + " '{' vs " + closeBraces + " '}') - the content looks truncated or malformed.");
        }

        // Every claimed matched service must actually be a real catalog entry, and its expected
        // Terraform resource type(s) must actually appear.
        Set<String> seenFieldIds = new LinkedHashSet<>();
        List<RequirementField> applicableFields = new ArrayList<>();
        for (RequirementField field : catalog.commonRequirements()) {
            if (seenFieldIds.add(field.id())) {
                applicableFields.add(field);
            }
        }
        for (String serviceId : command.matchedServices()) {
            var serviceOpt = catalog.findService(serviceId);
            if (serviceOpt.isEmpty()) {
                errors.add("matchedServices includes \"" + serviceId + "\", which is not in catalog v" + catalog.catalogVersion() + ".");
                continue;
            }
            GcpServiceDefinition service = serviceOpt.get();
            boolean anyResourceTypePresent = service.terraformResourceTypes().stream().anyMatch(type -> combined.contains("resource \"" + type + "\""));
            if (!anyResourceTypePresent) {
                errors.add("No " + String.join("/", service.terraformResourceTypes()) + " resource block found for matched service \"" + serviceId + "\".");
            }
            for (RequirementField field : service.requirements()) {
                if (seenFieldIds.add(field.id())) {
                    applicableFields.add(field);
                }
            }
        }

        // Re-derive required-field completeness independently - never trust an LLM-supplied claim.
        for (RequirementField field : applicableFields) {
            if (field.classification() == RequirementClassification.REQUIRED && !command.confirmedValues().containsKey(field.id())) {
                errors.add("Required field \"" + field.id() + "\" (" + field.label() + ") was never confirmed before Terraform generation.");
            } else if (field.classification() == RequirementClassification.REQUIRED) {
                Object value = command.confirmedValues().get(field.id());
                if (value != null && !combined.contains(String.valueOf(value))) {
                    warnings.add("Confirmed value for \"" + field.id() + "\" does not appear literally in the generated Terraform - it may be referenced via a variable/local instead, which is fine, but worth a second look.");
                }
            }
        }

        TerraformValidationStatus status = errors.isEmpty() ? TerraformValidationStatus.VALID : TerraformValidationStatus.INVALID;
        return new TerraformValidationResult(status, errors, warnings, status == TerraformValidationStatus.VALID);
    }
}
