package com.cead.gmail.application;

import com.cead.gmail.domain.EmailSummary;
import java.util.List;

public record EmailQueryResult(
        List<EmailSummary> emails, int count, List<String> accountsQueried, List<AccountQueryError> errors) {}
