package com.cead.prospect.saas;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Confirms this class fails fast rather than inventing a default when
 * MAILCHIMP_MONTHLY_REQUEST_LIMIT is unset - the real number is an unresolved product decision
 * (see F003 completion report), not something to guess at in code. Cannot easily test the
 * "configured" path without setting a real process environment variable, which JUnit does not
 * support portably - the fail-fast path is the behaviourally important one to lock in here.
 */
class EnvUsageLimitProviderTest {

    private final EnvUsageLimitProvider provider = new EnvUsageLimitProvider();

    @Test
    void failsFastWhenNoLimitIsConfiguredForTheProduct() {
        assertThatThrownBy(() -> provider.monthlyLimitFor("A_PRODUCT_THAT_HAS_NO_ENV_VAR_SET"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("A_PRODUCT_THAT_HAS_NO_ENV_VAR_SET_MONTHLY_REQUEST_LIMIT");
    }
}
