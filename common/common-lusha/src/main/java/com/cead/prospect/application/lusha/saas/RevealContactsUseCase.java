package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.ProspectEnrichmentResult;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.exception.ValidationException;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * F005's {@code revealContacts} capability - the one capability that actually spends Lusha
 * credits. Enforces, in order, before ever calling the provider: fields requested, explicit
 * confirmation, the {@code maxCredits} boundary against a freshly recomputed estimate, and a live
 * (never cached) provider credit-availability check. Only after all four pass is {@link
 * LushaClient#enrich} called - exactly once, never retried (see {@code LushaHttpClient}).
 */
@Service
public class RevealContactsUseCase {

    private final LushaClient lushaClient;

    public RevealContactsUseCase(LushaClient lushaClient) {
        this.lushaClient = lushaClient;
    }

    public LushaRevealResult execute(RevealContactsCommand command) {
        if (command.contacts() == null || command.contacts().isEmpty()) {
            throw new ValidationException("At least one contact is required to reveal.");
        }
        if (command.requestedFields() == null || command.requestedFields().isEmpty()) {
            throw new ValidationException(
                    "At least one requested field (EMAILS and/or PHONES) is required to reveal.");
        }

        int estimatedCredits = RevealCostEstimator.estimateCredits(command.contacts(), command.requestedFields());

        // No material spend without explicit confirmation - checked before any provider call.
        if (!command.confirmSpend()) {
            throw new CreditConfirmationRequiredException(estimatedCredits);
        }

        // maxCredits is the hard boundary: never spend more than the caller approved.
        if (estimatedCredits > command.maxCredits()) {
            throw new CreditCostChangedException(command.maxCredits(), estimatedCredits);
        }

        // Provider credits are independent of aloApp's own usage quota - checked live, never cached.
        ProviderCreditUsage before = lushaClient.getCreditUsage();
        if (estimatedCredits > before.creditsAvailable()) {
            throw new ProviderCreditsExhaustedException(estimatedCredits, before.creditsAvailable());
        }

        List<String> contactIds = command.contacts().stream().map(ContactRevealSelection::contactId).toList();
        ProspectEnrichmentResult result = lushaClient.enrich(contactIds, command.requestedFields());

        ProviderCreditUsage after = lushaClient.getCreditUsage();

        return new LushaRevealResult(
                estimatedCredits, result.creditsCharged(), after.creditsAvailable(), after.creditScope(), result.prospects());
    }
}
