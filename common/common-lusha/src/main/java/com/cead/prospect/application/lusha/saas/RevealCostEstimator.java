package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

/**
 * The one place F005 sums estimated Lusha reveal cost - purely from provider-reported
 * {@code canReveal} data the caller supplies, never from a hardcoded per-field price. Used
 * identically by both {@link QuoteContactRevealUseCase} (an estimate only) and
 * {@link RevealContactsUseCase} (the pre-execution {@code maxCredits} gate), so a quote and the
 * reveal it approved are always computed the same way.
 */
final class RevealCostEstimator {

    private RevealCostEstimator() {}

    static int estimateCredits(List<ContactRevealSelection> contacts, List<RevealField> requestedFields) {
        int total = 0;
        for (ContactRevealSelection contact : contacts) {
            for (RevealField field : requestedFields) {
                Integer credits = contact.canReveal().get(field);
                if (credits != null) {
                    total += credits;
                }
            }
        }
        return total;
    }
}
