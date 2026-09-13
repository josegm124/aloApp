package com.cead.platform.application.usage;

/**
 * {@code warning} is true once remaining drops to 10% of the limit or below - future behavior
 * this record already supports, even though F003 only needs to carry the flag through to the
 * response envelope's {@code warnings} array.
 */
public record UsageCheckResult(String product, String period, long used, long limit, long remaining, boolean warning) {}
