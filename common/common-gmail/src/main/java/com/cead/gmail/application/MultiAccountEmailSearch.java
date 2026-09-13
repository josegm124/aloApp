package com.cead.gmail.application;

import com.cead.gmail.application.port.GmailClient;
import com.cead.gmail.domain.ConnectedGmailAccount;
import com.cead.gmail.domain.EmailSummary;
import com.cead.gmail.domain.GmailPermissionDeniedException;
import com.cead.gmail.domain.GmailProviderUnavailableException;
import com.cead.gmail.domain.GmailReauthorizationRequiredException;
import com.cead.platform.domain.user.UserId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shared fan-out logic for {@link ListEmailsUseCase} and {@link SearchEmailsUseCase}: run the same
 * query across every account the caller selected, merge and sort by date (newest first), and
 * collect one account's failure as a per-account error rather than failing the whole call - one
 * revoked/expired connected account never blocks results from the caller's other accounts.
 */
final class MultiAccountEmailSearch {

    private MultiAccountEmailSearch() {}

    static EmailQueryResult execute(
            GmailAccountResolver accountResolver,
            GmailAccessTokenResolver tokenResolver,
            GmailClient gmailClient,
            UserId userId,
            String accountEmail,
            String query,
            int limit) {
        List<ConnectedGmailAccount> accounts = accountResolver.resolve(userId, accountEmail);

        List<EmailSummary> emails = new ArrayList<>();
        List<AccountQueryError> errors = new ArrayList<>();
        for (ConnectedGmailAccount account : accounts) {
            try {
                String accessToken = tokenResolver.resolveAccessToken(account);
                emails.addAll(gmailClient.listEmails(accessToken, account.email(), query, limit));
            } catch (GmailReauthorizationRequiredException e) {
                errors.add(new AccountQueryError(account.email(), "GMAIL_REAUTHORIZATION_REQUIRED", e.getMessage()));
            } catch (GmailPermissionDeniedException e) {
                errors.add(new AccountQueryError(account.email(), "GMAIL_PERMISSION_DENIED", e.getMessage()));
            } catch (GmailProviderUnavailableException e) {
                errors.add(new AccountQueryError(account.email(), "GMAIL_PROVIDER_UNAVAILABLE", e.getMessage()));
            }
        }

        emails.sort(Comparator.comparing(EmailSummary::date).reversed());
        List<EmailSummary> limited = emails.size() > limit ? emails.subList(0, limit) : emails;
        return new EmailQueryResult(
                List.copyOf(limited),
                limited.size(),
                accounts.stream().map(ConnectedGmailAccount::email).toList(),
                errors);
    }
}
