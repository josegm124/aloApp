package com.cead.platform.domain.token;

/** Outbound port for generating the raw, opaque refresh-token value handed to the client. */
public interface RefreshTokenGenerator {

    /** A cryptographically random, URL-safe opaque string. Never a JWT. */
    String generate();
}
