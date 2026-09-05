package com.cead.prospect.exception;

/** A named upstream resource (campaign, audience) does not exist for this account. */
public class ResourceNotFoundException extends ProspectAutomationException {

    public ResourceNotFoundException(ErrorCode errorCode, String message, String technicalDetail) {
        super(errorCode, message, technicalDetail);
    }
}
