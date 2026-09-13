package com.cead.gmail.application;

import com.cead.gmail.application.port.GmailClient;
import org.springframework.stereotype.Component;

@Component
public class SearchEmailsUseCase {

    private final GmailAccountResolver accountResolver;
    private final GmailAccessTokenResolver tokenResolver;
    private final GmailClient gmailClient;
    private final GmailQueryBuilder queryBuilder;

    public SearchEmailsUseCase(
            GmailAccountResolver accountResolver,
            GmailAccessTokenResolver tokenResolver,
            GmailClient gmailClient,
            GmailQueryBuilder queryBuilder) {
        this.accountResolver = accountResolver;
        this.tokenResolver = tokenResolver;
        this.gmailClient = gmailClient;
        this.queryBuilder = queryBuilder;
    }

    public EmailQueryResult execute(SearchEmailsCommand command) {
        String query =
                queryBuilder.build(
                        command.fromDate(),
                        command.toDate(),
                        command.unread(),
                        command.sender(),
                        command.recipient(),
                        command.subject(),
                        command.keywords());
        return MultiAccountEmailSearch.execute(
                accountResolver, tokenResolver, gmailClient, command.userId(), command.accountEmail(), query, command.limit());
    }
}
