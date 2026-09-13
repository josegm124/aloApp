package com.cead.prospect.application.lusha.saas;

/**
 * Lusha's own credit balance for the credential this integration uses cannot cover the requested
 * reveal - checked freshly via {@code LushaClient#getCreditUsage()} immediately before executing,
 * never against a private per-aloApp-user ledger (F005 planning §13.2: provider credits are
 * provider-owned state, aloApp never invents an isolated balance).
 */
public class ProviderCreditsExhaustedException extends RuntimeException {

    private final int requiredCredits;
    private final long availableCredits;

    public ProviderCreditsExhaustedException(int requiredCredits, long availableCredits) {
        super(
                "Lusha reports only "
                        + availableCredits
                        + " credit(s) available for this integration's credential, less than the "
                        + requiredCredits
                        + " required. Nothing was revealed.");
        this.requiredCredits = requiredCredits;
        this.availableCredits = availableCredits;
    }

    public int requiredCredits() {
        return requiredCredits;
    }

    public long availableCredits() {
        return availableCredits;
    }
}
