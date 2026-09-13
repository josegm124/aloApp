package com.cead.platform.domain.secret;

/** Thrown by {@link SecretStore#retrieve} when no value exists for the given reference. */
public class SecretNotFoundException extends RuntimeException {

    public SecretNotFoundException(String secretRef) {
        super("No secret is stored for reference '" + secretRef + "'.");
    }
}
