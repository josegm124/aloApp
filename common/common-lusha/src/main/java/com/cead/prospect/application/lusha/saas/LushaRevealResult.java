package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.CreditScope;
import com.cead.prospect.domain.model.lusha.Prospect;
import java.util.List;

/**
 * {@code estimatedCredits} (aloApp's pre-flight estimate) and {@code creditsCharged} (Lusha's own
 * {@code billing.creditsCharged} for this call) are intentionally kept distinct - they may differ,
 * and neither is ever presented as the other.
 */
public record LushaRevealResult(
        int estimatedCredits, int creditsCharged, long creditsRemaining, CreditScope creditScope, List<Prospect> prospects) {

    public LushaRevealResult {
        prospects = prospects == null ? List.of() : List.copyOf(prospects);
    }
}
