package com.cead.platform.response;

public record SaasError(String code, String message, String field, String suggestion) {

    public static SaasError of(String code, String message, String suggestion) {
        return new SaasError(code, message, null, suggestion);
    }
}
