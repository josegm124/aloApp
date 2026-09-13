package com.cead.gmail.lambda;

import com.cead.gmail.domain.ConnectedGmailAccount;

record ConnectedGmailAccountData(String accountId, String email, String status) {

    static ConnectedGmailAccountData from(ConnectedGmailAccount account) {
        return new ConnectedGmailAccountData(account.email(), account.email(), account.status().name());
    }
}
