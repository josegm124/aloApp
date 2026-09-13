package com.cead.platform.response;

import java.util.List;

/** The standard SaaS success envelope - the reference shape every later product Lambda reuses. */
public record SaasSuccessResponse(boolean success, Object data, UsageInfo usage, List<String> warnings, String executionId) {

    public static SaasSuccessResponse of(Object data, UsageInfo usage, List<String> warnings, String executionId) {
        return new SaasSuccessResponse(true, data, usage, warnings == null ? List.of() : warnings, executionId);
    }
}
