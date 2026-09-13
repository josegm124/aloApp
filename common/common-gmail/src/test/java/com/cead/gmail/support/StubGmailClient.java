package com.cead.gmail.support;

import com.cead.gmail.application.port.GmailClient;
import com.cead.gmail.domain.EmailMessage;
import com.cead.gmail.domain.EmailSummary;
import com.cead.gmail.domain.GmailPermissionDeniedException;
import com.cead.gmail.domain.GmailProviderUnavailableException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Unit-test-only double. Never used in production. Keyed by accessToken, so tests can simulate per-account behavior. */
public class StubGmailClient implements GmailClient {

    public final Map<String, List<EmailSummary>> emailsByAccessToken = new HashMap<>();
    public final Map<String, EmailMessage> messagesById = new HashMap<>();
    public final Map<String, String> profileEmailByAccessToken = new HashMap<>();
    public String deniedForAccessToken;
    public String unavailableForAccessToken;
    public final List<String> queriesReceived = new ArrayList<>();

    @Override
    public List<EmailSummary> listEmails(String accessToken, String accountEmail, String query, int limit) {
        queriesReceived.add(query);
        if (accessToken.equals(deniedForAccessToken)) {
            throw new GmailPermissionDeniedException("stub: permission denied");
        }
        if (accessToken.equals(unavailableForAccessToken)) {
            throw new GmailProviderUnavailableException("stub: provider unavailable", null);
        }
        List<EmailSummary> emails = emailsByAccessToken.getOrDefault(accessToken, List.of());
        return emails.size() > limit ? emails.subList(0, limit) : emails;
    }

    @Override
    public EmailMessage getEmail(String accessToken, String accountEmail, String messageId) {
        EmailMessage message = messagesById.get(messageId);
        if (message == null) {
            throw new IllegalStateException("stub has no message for " + messageId);
        }
        return message;
    }

    @Override
    public String fetchProfileEmail(String accessToken) {
        String email = profileEmailByAccessToken.get(accessToken);
        if (email == null) {
            throw new IllegalStateException("stub has no profile email for access token " + accessToken);
        }
        return email;
    }
}
