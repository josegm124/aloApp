package com.cead.gcpterraform.lambda;

import com.cead.gcpterraform.application.ValidateTerraformCommand;
import java.util.List;
import java.util.Map;

record ValidateGeneratedTerraformLambdaRequest(Map<String, String> terraformFiles, List<String> matchedServices, Map<String, Object> confirmedValues) {

    ValidateTerraformCommand toCommand() {
        return new ValidateTerraformCommand(terraformFiles, matchedServices, confirmedValues);
    }
}
