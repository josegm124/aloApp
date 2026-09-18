package com.cead.gcpterraform.lambda;

import com.cead.gcpterraform.application.ValidateInfrastructureRequestCommand;
import java.util.List;
import java.util.Map;

record ValidateGcpInfrastructureRequestLambdaRequest(String intentSummary, List<String> detectedServices, Map<String, Object> confirmedValues) {

    ValidateInfrastructureRequestCommand toCommand() {
        return new ValidateInfrastructureRequestCommand(intentSummary, detectedServices, confirmedValues);
    }
}
