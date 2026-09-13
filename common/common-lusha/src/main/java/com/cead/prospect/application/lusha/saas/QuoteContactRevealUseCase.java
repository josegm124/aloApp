package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.exception.ValidationException;
import org.springframework.stereotype.Service;

/**
 * F005's {@code quoteContactReveal} capability. Never performs a reveal itself, never spends a
 * credit: the estimate comes only from provider-reported {@code canReveal} data the caller
 * supplies (from a prior search) plus a live, uncached credit-balance read.
 */
@Service
public class QuoteContactRevealUseCase {

    private final LushaClient lushaClient;

    public QuoteContactRevealUseCase(LushaClient lushaClient) {
        this.lushaClient = lushaClient;
    }

    public LushaQuote execute(QuoteContactRevealCommand command) {
        if (command.contacts() == null || command.contacts().isEmpty()) {
            throw new ValidationException("At least one contact is required to quote a reveal.");
        }
        if (command.requestedFields() == null || command.requestedFields().isEmpty()) {
            throw new ValidationException(
                    "At least one requested field (EMAILS and/or PHONES) is required to quote a reveal.");
        }

        int estimatedCredits = RevealCostEstimator.estimateCredits(command.contacts(), command.requestedFields());
        ProviderCreditUsage usage = lushaClient.getCreditUsage();

        return new LushaQuote(
                estimatedCredits,
                usage.creditsAvailable(),
                usage.creditsAvailable() - estimatedCredits,
                usage.creditScope(),
                estimatedCredits > 0);
    }
}
