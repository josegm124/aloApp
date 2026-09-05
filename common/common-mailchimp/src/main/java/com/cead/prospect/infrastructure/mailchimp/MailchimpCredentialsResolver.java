package com.cead.prospect.infrastructure.mailchimp;

import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.config.MailchimpProperties;
import com.cead.prospect.exception.SecretNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * Turns Keychain entries into the values the Mailchimp adapter needs.
 *
 * <p>Separate from the HTTP client so that "where do credentials come from" and "how do we talk
 * HTTP" stay independent.
 *
 * <p>Convenience worth noting: a Mailchimp API key ends in {@code -<datacentre>} (for example
 * {@code …-us21}). When the dedicated server-prefix entry is absent — or is registered but does not
 * actually hold a bare prefix (e.g. a full API key was stored there by mistake) — the prefix is
 * derived from the key instead, so a working setup needs one correct value rather than two.
 */
@Component
public class MailchimpCredentialsResolver {

    private static final java.util.regex.Pattern SERVER_PREFIX_SHAPE =
            java.util.regex.Pattern.compile("[a-z]{2,4}\\d{1,3}");

    private final SecretProvider secretProvider;
    private final MailchimpProperties properties;

    public MailchimpCredentialsResolver(
            SecretProvider secretProvider, MailchimpProperties properties) {
        this.secretProvider = secretProvider;
        this.properties = properties;
    }

    MailchimpCredentials resolve() {
        String apiKey = secretProvider.require(MailchimpSecretName.MAILCHIMP_API_KEY);
        String prefix = resolveServerPrefix(apiKey);
        return new MailchimpCredentials(apiKey, prefix, baseUrlFor(prefix));
    }

    /**
     * Prefers the registered server-prefix secret, but only when it actually looks like one
     * ({@code us21}, not a full API key or anything else). A registered value that fails the shape
     * check is silently bypassed in favour of deriving the prefix from the API key, rather than
     * being sent to Mailchimp as a hostname and failing at the network layer with an opaque DNS
     * error.
     */
    private String resolveServerPrefix(String apiKey) {
        if (secretProvider.isConfigured(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX)) {
            String registered = secretProvider.require(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX).strip();
            if (SERVER_PREFIX_SHAPE.matcher(registered).matches()) {
                return registered;
            }
        }
        return deriveServerPrefix(apiKey);
    }

    /**
     * The account's data centre determines the host, so the base URL cannot be static configuration
     * — it depends on a value that only comes out of the Keychain.
     */
    private String baseUrlFor(String serverPrefix) {
        String override = properties.baseUrlOverride();
        if (override != null && !override.isBlank()) {
            return override.endsWith("/") ? override.substring(0, override.length() - 1) : override;
        }
        return "https://%s.api.mailchimp.com/3.0".formatted(serverPrefix);
    }

    /**
     * Mailchimp authenticates with HTTP Basic where the username is arbitrary and the password is
     * the API key. "anystring" is the value Mailchimp's own documentation uses.
     */
    String basicAuthHeader(MailchimpCredentials credentials) {
        String raw = "anystring:" + credentials.apiKey();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private String deriveServerPrefix(String apiKey) {
        int dash = apiKey.lastIndexOf('-');
        String candidate = dash >= 0 ? apiKey.substring(dash + 1).strip() : "";
        // A data-centre prefix looks like "us21" / "us7": letters then digits.
        if (!SERVER_PREFIX_SHAPE.matcher(candidate).matches()) {
            throw new SecretNotFoundException(
                    ("The Mailchimp data centre prefix is not registered and could not be derived"
                                    + " from the API key. Register it with: security"
                                    + " add-generic-password -s %s -w")
                            .formatted(MailchimpSecretName.MAILCHIMP_SERVER_PREFIX.account()),
                    // Deliberately reports only the shape, never the key or the candidate value.
                    "api key does not end in a recognisable -<dc> suffix");
        }
        return candidate;
    }
}
