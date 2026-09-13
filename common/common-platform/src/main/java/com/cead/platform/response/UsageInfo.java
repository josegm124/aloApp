package com.cead.platform.response;

import com.cead.platform.application.usage.UsageCheckResult;

public record UsageInfo(String product, long used, long limit, long remaining) {

    public static UsageInfo from(UsageCheckResult result) {
        return new UsageInfo(result.product(), result.used(), result.limit(), result.remaining());
    }
}
