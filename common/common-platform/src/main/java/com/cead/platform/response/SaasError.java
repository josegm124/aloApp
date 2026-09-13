package com.cead.platform.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code quotedCredits}/{@code currentRequiredCredits} are an F005 (Lusha) additive extension for
 * {@code CREDIT_COST_CHANGED} - null (and omitted from the JSON body, via the class-level
 * {@code @JsonInclude}) for every other error, so no existing product's error shape changes.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SaasError(
        String code, String message, String field, Long quotedCredits, Long currentRequiredCredits, String suggestion) {

    public static SaasError of(String code, String message, String suggestion) {
        return new SaasError(code, message, null, null, null, suggestion);
    }

    /** For {@code CREDIT_COST_CHANGED}: the cost the caller approved vs. what is currently required. */
    public static SaasError ofCreditCostChanged(
            String code, String message, long quotedCredits, long currentRequiredCredits, String suggestion) {
        return new SaasError(code, message, null, quotedCredits, currentRequiredCredits, suggestion);
    }
}
