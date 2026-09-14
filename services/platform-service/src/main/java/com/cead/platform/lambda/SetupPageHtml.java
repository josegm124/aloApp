package com.cead.platform.lambda;

/**
 * Minimal, dependency-free HTML for the Stage 4 setup page (B5: "no S3/CloudFront, minimal page,
 * no complex portal"). Plain inline styling, no external assets, no JavaScript - the browser only
 * ever needs to render a form and POST it back to this same URL.
 */
final class SetupPageHtml {

    private SetupPageHtml() {}

    private static final String STYLE =
            "body{font-family:system-ui,sans-serif;max-width:420px;margin:80px auto;padding:0 16px;color:#1a1a1a}"
                    + "h1{font-size:1.25rem}input{width:100%;padding:8px;margin:12px 0;font-size:1rem;"
                    + "box-sizing:border-box}button{padding:8px 16px;font-size:1rem;cursor:pointer}"
                    + "p.hint{color:#666;font-size:0.9rem}";

    static String form(String provider) {
        String displayName = escape(capitalize(provider));
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Connect " + displayName
                + "</title><style>" + STYLE + "</style></head><body>"
                + "<h1>Connect " + displayName + " to aloApp</h1>"
                + "<p class=\"hint\">Paste your " + displayName + " API key below. It is sent directly to aloApp"
                + " and never shown to anyone else.</p>"
                + "<form method=\"POST\"><input type=\"password\" name=\"apiKey\" placeholder=\"API key\" autofocus>"
                + "<button type=\"submit\">Connect</button></form></body></html>";
    }

    static String success(String provider) {
        String displayName = escape(capitalize(provider));
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Connected</title><style>" + STYLE
                + "</style></head><body><h1>" + displayName + " connected</h1>"
                + "<p>You can close this tab and go back to aloApp.</p></body></html>";
    }

    static String invalidLink() {
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Link expired</title><style>" + STYLE
                + "</style></head><body><h1>This link is no longer valid</h1>"
                + "<p class=\"hint\">It may have already been used, or expired. Request a new connect link from"
                + " aloApp.</p></body></html>";
    }

    static String validationError(String message) {
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>Try again</title><style>" + STYLE
                + "</style></head><body><h1>Try again</h1><p>" + escape(message) + "</p></body></html>";
    }

    private static String capitalize(String provider) {
        if (provider == null || provider.isBlank()) {
            return "";
        }
        String lower = provider.toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String escape(String value) {
        return value == null
                ? ""
                : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
