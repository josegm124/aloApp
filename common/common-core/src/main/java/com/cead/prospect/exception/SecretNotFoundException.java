package com.cead.prospect.exception;

/**
 * A credential required for the operation is not registered in the macOS Keychain.
 *
 * <p>The message names the Keychain service/account to create, never the value.
 */
public class SecretNotFoundException extends ProspectAutomationException {

    public SecretNotFoundException(String message, String technicalDetail) {
        super(ErrorCode.SECRET_NOT_FOUND, message, technicalDetail);
    }
}
