package com.cead.platform.support;

import com.cead.platform.domain.usage.UsageLimitProvider;

/** Unit-test-only fixture. The number here is an arbitrary test value, never a product decision. */
public class FixedUsageLimitProvider implements UsageLimitProvider {

    private final long limit;

    public FixedUsageLimitProvider(long limit) {
        this.limit = limit;
    }

    @Override
    public long monthlyLimitFor(String product) {
        return limit;
    }
}
