package com.cead.gmail.application;

import com.cead.gmail.application.port.GmailClient;
import org.springframework.stereotype.Component;

@Component
public class ListEmailsUseCase {

    private final GmailAccountResolver accountResolver;
    private final GmailAccessTokenResolver tokenResolver;
    private final GmailClient gmailClient;

    public ListEmailsUseCase(
            GmailAccountResolver accountResolver, GmailAccessTokenResolver tokenResolver, GmailClient gmailClient) {
        this.accountResolver = accountResolver;
        this.tokenResolver = tokenResolver;
        this.gmailClient = gmailClient;
    }

    public EmailQueryResult execute(ListEmailsCommand command) {
        String query;
        if (Boolean.TRUE.equals(command.unread())) {
            query = "is:unread";
        } else if (Boolean.FALSE.equals(command.unread())) {
            query = "is:read";
        } else {
            query = "";
        }
        return MultiAccountEmailSearch.execute(
                accountResolver, tokenResolver, gmailClient, command.userId(), command.accountEmail(), query, command.limit());
    }
}
