package com.cead.platform.domain.user;

/** Thrown by registration when the email is already in use. */
public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException(String message) {
        super(message);
    }
}
