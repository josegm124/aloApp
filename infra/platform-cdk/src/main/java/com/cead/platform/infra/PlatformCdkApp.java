package com.cead.platform.infra;

import software.amazon.awscdk.App;

public final class PlatformCdkApp {

    private PlatformCdkApp() {}

    public static void main(String[] args) {
        App app = new App();
        new PlatformStack(app, "AloAppPlatformStack");
        app.synth();
    }
}
