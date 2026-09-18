package com.cead.gcpterraform.lambda;

/** Wraps a request-body parse failure (bad JSON, wrong shape) into a mappable runtime exception. */
final class MalformedRequestException extends RuntimeException {

    MalformedRequestException(Throwable cause) {
        super("Request body could not be parsed.", cause);
    }
}
