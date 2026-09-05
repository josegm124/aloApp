package com.cead.prospect.exception;

/** This application's own configuration cannot support the requested operation yet. */
public class ConfigurationException extends ProspectAutomationException {

    public ConfigurationException(String message, String technicalDetail) {
        super(ErrorCode.CONFIGURATION_ERROR, message, technicalDetail);
    }
}
