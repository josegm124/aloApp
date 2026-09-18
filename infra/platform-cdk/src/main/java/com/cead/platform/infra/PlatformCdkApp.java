package com.cead.platform.infra;

import software.amazon.awscdk.App;

public final class PlatformCdkApp {

    private PlatformCdkApp() {}

    /**
     * PROD preparation: {@code -c environment=prod} (or {@code cdk.json}'s {@code context})
     * selects which environment to synthesize - defaults to {@code "dev"} when unset, so every
     * existing `cdk synth`/`diff`/`deploy` invocation against the live DEV stack keeps working
     * completely unchanged. {@code prod} synthesizes a separate stack id ({@code
     * AloAppPlatformProdStack}, the user's own closed naming decision) with its own parallel
     * resource names (see {@code PlatformStack.envName}/{@code envSecretName}) - deployed into the
     * SAME AWS account/region as dev ({@code 830814652644}/{@code us-east-1}, profile
     * {@code aloapp-dev} - a closed decision, updated mid-prep from an earlier "separate account"
     * draft), never a separate one.
     */
    public static void main(String[] args) {
        App app = new App();
        Object environmentContext = app.getNode().tryGetContext("environment");
        String environment = environmentContext == null ? "dev" : environmentContext.toString();
        if (!"dev".equals(environment) && !"prod".equals(environment)) {
            throw new IllegalArgumentException(
                    "Unknown environment '" + environment + "' - must be \"dev\" or \"prod\" (pass -c environment=prod to target prod).");
        }
        String stackId = "prod".equals(environment) ? "AloAppPlatformProdStack" : "AloAppPlatformStack";
        new PlatformStack(app, stackId, environment);
        app.synth();
    }
}
