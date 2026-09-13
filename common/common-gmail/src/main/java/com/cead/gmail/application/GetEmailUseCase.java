package com.cead.gmail.application;

import com.cead.gmail.application.port.GmailClient;
import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.EmailMessage;
import org.springframework.stereotype.Component;

@Component
public class GetEmailUseCase {

    private final GmailAccountResolver accountResolver;
    private final GmailAccessTokenResolver tokenResolver;
    private final GmailClient gmailClient;

    public GetEmailUseCase(
            GmailAccountResolver accountResolver, GmailAccessTokenResolver tokenResolver, GmailClient gmailClient) {
        this.accountResolver = accountResolver;
        this.tokenResolver = tokenResolver;
        this.gmailClient = gmailClient;
    }

    public EmailMessage execute(GetEmailCommand command) {
        ConnectedGmailAccount account = accountResolver.resolveOne(command.userId(), command.accountEmail());
        String accessToken = tokenResolver.resolveAccessToken(account);
        return gmailClient.getEmail(accessToken, account.email(), command.messageId());
    }
}
