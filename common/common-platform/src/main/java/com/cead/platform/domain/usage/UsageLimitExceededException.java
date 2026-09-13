package com.cead.platform.domain.usage;

public class UsageLimitExceededException extends RuntimeException {

    private final String product;
    private final String period;
    private final long limit;

    public UsageLimitExceededException(String product, String period, long limit) {
        super(
                "Monthly usage limit reached for product '"
                        + product
                        + "' in period "
                        + period
                        + " (limit="
                        + limit
                        + ").");
        this.product = product;
        this.period = period;
        this.limit = limit;
    }

    public String product() {
        return product;
    }

    public String period() {
        return period;
    }

    public long limit() {
        return limit;
    }
}
