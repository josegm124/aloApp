package com.cead.meeting.lambda;

/** The request body could not be parsed into the expected shape. Maps to a 400 VALIDATION_ERROR. */
class MalformedRequestException extends RuntimeException {

    MalformedRequestException(Throwable cause) {
        super("Request body could not be parsed.", cause);
    }
}
