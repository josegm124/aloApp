package com.cead.gmail.lambda;

import com.cead.gmail.application.AccountQueryError;
import com.cead.gmail.application.EmailQueryResult;
import com.cead.gmail.domain.EmailSummary;
import java.util.List;

record EmailQueryResponseData(
        List<EmailSummary> emails, int count, List<String> accountsQueried, List<AccountQueryError> errors) {

    static EmailQueryResponseData from(EmailQueryResult result) {
        return new EmailQueryResponseData(result.emails(), result.count(), result.accountsQueried(), result.errors());
    }
}
