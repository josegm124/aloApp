package com.cead.platform.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The standard SaaS success envelope - the reference shape every later product Lambda reuses.
 *
 * <p>{@code providerUsage} is an F005 (Lusha) additive extension: absent (and omitted from the
 * JSON body entirely, via the class-level {@code @JsonInclude}) for every product that has no
 * independent provider-side credit/usage concept - Mailchimp and Gmail's existing responses are
 * byte-for-byte unchanged by this field's addition.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SaasSuccessResponse(
        boolean success, Object data, UsageInfo usage, ProviderUsageInfo providerUsage, List<String> warnings, String executionId) {

    public static SaasSuccessResponse of(Object data, UsageInfo usage, List<String> warnings, String executionId) {
        return new SaasSuccessResponse(true, data, usage, null, warnings == null ? List.of() : warnings, executionId);
    }

    public static SaasSuccessResponse of(
            Object data, UsageInfo usage, ProviderUsageInfo providerUsage, List<String> warnings, String executionId) {
        return new SaasSuccessResponse(true, data, usage, providerUsage, warnings == null ? List.of() : warnings, executionId);
    }
}
