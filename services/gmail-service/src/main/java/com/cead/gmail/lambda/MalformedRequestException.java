package com.cead.gmail.lambda;

/** The request could not be parsed into the expected shape. Maps to a 400 VALIDATION_ERROR. */
class MalformedRequestException extends RuntimeException {

    MalformedRequestException(Throwable cause) {
        super("Request could not be parsed.", cause);
    }

    MalformedRequestException(String message) {
        super(message);
    }
}
