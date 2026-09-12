package com.cead.platform.support;

import java.security.SecureRandom;
import java.util.Base64;

/** A fresh, valid 256-bit base64 HMAC key per test run - never a real secret. */
public final class TestSigningKeys {

    private TestSigningKeys() {}

    public static String generate() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
