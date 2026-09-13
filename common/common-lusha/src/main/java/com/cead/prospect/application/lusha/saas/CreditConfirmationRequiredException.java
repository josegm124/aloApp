package com.cead.prospect.application.lusha.saas;

/**
 * A material Lusha reveal/enrich was requested without {@code confirmSpend=true}. Thrown before
 * any provider call is made - the LLM must never autonomously trigger a credit-consuming call.
 */
public class CreditConfirmationRequiredException extends RuntimeException {

    private final int estimatedCredits;

    public CreditConfirmationRequiredException(int estimatedCredits) {
        super(
                "Revealing these contacts is estimated to cost "
                        + estimatedCredits
                        + " Lusha credit(s) and requires explicit confirmation (confirmSpend=true) before"
                        + " executing. Nothing was revealed.");
        this.estimatedCredits = estimatedCredits;
    }

    public int estimatedCredits() {
        return estimatedCredits;
    }
}
