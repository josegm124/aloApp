package com.cead.prospect.saas;

import com.cead.platform.domain.usage.UsageLimitProvider;
import java.util.Locale;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Reads the configured monthly request limit from an environment variable named
 * {@code <PRODUCT>_MONTHLY_REQUEST_LIMIT} (e.g. {@code MAILCHIMP_MONTHLY_REQUEST_LIMIT}). Fails
 * fast if unset - the real business number is an unresolved product/commercial decision (flagged,
 * not hardcoded - see F003 completion report), so this class must never invent a default.
 */
@Component
@Profile("saas")
public class EnvUsageLimitProvider implements UsageLimitProvider {

    @Override
    public long monthlyLimitFor(String product) {
        String envVar = product.toUpperCase(Locale.ROOT) + "_MONTHLY_REQUEST_LIMIT";
        String value = System.getenv(envVar);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "No monthly usage limit configured for product '"
                            + product
                            + "'. Set "
                            + envVar
                            + " - this is an unresolved product/commercial decision, not a default"
                            + " this code will ever invent.");
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(envVar + " must be a whole number, got '" + value + "'.", e);
        }
    }
}
