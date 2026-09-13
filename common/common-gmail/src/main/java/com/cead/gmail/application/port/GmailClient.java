package com.cead.gmail.application.port;

import com.cead.gmail.domain.EmailMessage;
import com.cead.gmail.domain.EmailSummary;
import java.util.List;

/**
 * Outbound port to the Gmail Data API itself (never OAuth token endpoints - see
 * {@link GoogleOAuthConnectFlow}). Every method takes a valid, already-fresh access token for one
 * specific connected account - this port never caches or refreshes credentials, and never talks to
 * more than the one account the caller authenticated as.
 */
public interface GmailClient {

    /** {@code accountEmail} is only ever used to tag the returned summaries - it plays no role in authentication. */
    List<EmailSummary> listEmails(String accessToken, String accountEmail, String query, int limit);

    EmailMessage getEmail(String accessToken, String accountEmail, String messageId);

    /** The Gmail address behind this access token - used once, right after OAuth exchange, to discover which account was just connected. */
    String fetchProfileEmail(String accessToken);
}
