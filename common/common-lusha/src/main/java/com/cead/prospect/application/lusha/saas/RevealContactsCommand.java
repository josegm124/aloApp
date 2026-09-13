package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

/**
 * @param maxCredits the hard security boundary the caller approved - if the freshly recomputed
 *     cost exceeds this, execution is refused with {@link CreditCostChangedException} rather than
 *     spending more than approved.
 */
public record RevealContactsCommand(
        List<ContactRevealSelection> contacts, List<RevealField> requestedFields, boolean confirmSpend, int maxCredits) {}
