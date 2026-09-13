package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.RevealField;
import java.util.List;

public record QuoteContactRevealCommand(List<ContactRevealSelection> contacts, List<RevealField> requestedFields) {}
