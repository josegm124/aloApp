package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.saas.LushaQuote;
import java.util.List;

public record LushaQuoteLambdaData(int contacts, List<String> requestedFields, int estimatedCredits, boolean requiresConfirmation) {

    public static LushaQuoteLambdaData from(int contactCount, List<String> requestedFields, LushaQuote quote) {
        return new LushaQuoteLambdaData(contactCount, requestedFields, quote.estimatedCredits(), quote.requiresConfirmation());
    }
}
