package com.cead.prospect.application.lusha.saas;

/**
 * The freshly-recomputed cost of a reveal exceeds the caller's approved {@code maxCredits} - the
 * hard security boundary. Thrown before any provider enrich call is made; the caller must inform
 * the user of the new cost and request confirmation again. aloApp never silently spends more
 * provider credits than the caller approved.
 */
public class CreditCostChangedException extends RuntimeException {

    private final int quotedCredits;
    private final int currentRequiredCredits;

    public CreditCostChangedException(int quotedCredits, int currentRequiredCredits) {
        super(
                "The current required Lusha credit cost ("
                        + currentRequiredCredits
                        + ") exceeds the approved maxCredits ("
                        + quotedCredits
                        + "). Nothing was revealed.");
        this.quotedCredits = quotedCredits;
        this.currentRequiredCredits = currentRequiredCredits;
    }

    public int quotedCredits() {
        return quotedCredits;
    }

    public int currentRequiredCredits() {
        return currentRequiredCredits;
    }
}
