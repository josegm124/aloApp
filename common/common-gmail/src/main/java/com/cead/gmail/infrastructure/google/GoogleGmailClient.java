package com.cead.gmail.infrastructure.google;

import com.cead.gmail.application.port.GmailClient;
import com.cead.gmail.domain.Attachment;
import com.cead.gmail.domain.EmailMessage;
import com.cead.gmail.domain.EmailSummary;
import com.cead.gmail.domain.GmailPermissionDeniedException;
import com.cead.gmail.domain.GmailProviderUnavailableException;
import com.google.api.client.googleapis.auth.oauth2.GoogleCredential;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartBody;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.google.api.services.gmail.model.Profile;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Real {@link GmailClient} using Google's official Gmail API Java client - a Java port of
 * {@code mcp/email-mcp}'s {@code GmailClient} reference behavior (header decoding, recipient
 * parsing, plain-text/HTML body extraction), reorganized around Java idioms rather than mirrored
 * line-for-line.
 */
@Component
public class GoogleGmailClient implements GmailClient {

    private static final List<String> METADATA_HEADERS = List.of("From", "To", "Cc", "Bcc", "Subject", "Date");
    private static final JsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();
    private static final String APPLICATION_NAME = "aloApp";
    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset\\s*=\\s*[\"']?([^;\"'\\s]+)", Pattern.CASE_INSENSITIVE);

    private final HttpTransport httpTransport;

    public GoogleGmailClient() {
        this.httpTransport = newTrustedTransport();
    }

    @Override
    public List<EmailSummary> listEmails(String accessToken, String accountEmail, String query, int limit) {
        Gmail service = buildService(accessToken);
        try {
            ListMessagesResponse response =
                    service.users()
                            .messages()
                            .list("me")
                            .setQ(query == null || query.isBlank() ? null : query)
                            .setMaxResults((long) limit)
                            .setIncludeSpamTrash(false)
                            .execute();
            List<Message> refs = response.getMessages();
            if (refs == null || refs.isEmpty()) {
                return List.of();
            }
            List<EmailSummary> summaries = new ArrayList<>();
            for (Message ref : refs) {
                Message message =
                        service.users()
                                .messages()
                                .get("me", ref.getId())
                                .setFormat("metadata")
                                .setMetadataHeaders(METADATA_HEADERS)
                                .execute();
                summaries.add(toSummary(message, accountEmail));
            }
            return summaries;
        } catch (GoogleJsonResponseException e) {
            throw translate(e, "list messages");
        } catch (IOException e) {
            throw new GmailProviderUnavailableException("Could not reach Gmail to list messages.", e);
        }
    }

    @Override
    public EmailMessage getEmail(String accessToken, String accountEmail, String messageId) {
        if (messageId == null || messageId.isBlank()) {
            throw new IllegalArgumentException("messageId must not be blank.");
        }
        Gmail service = buildService(accessToken);
        try {
            Message message = service.users().messages().get("me", messageId.trim()).setFormat("full").execute();
            EmailSummary summary = toSummary(message, accountEmail);
            MessagePart payload = message.getPayload();
            String body = payload == null ? "" : extractBody(payload);
            List<Attachment> attachments = payload == null ? List.of() : extractAttachments(payload);
            List<String> labels =
                    message.getLabelIds() == null ? List.of() : message.getLabelIds().stream().sorted().toList();
            return new EmailMessage(
                    summary.id(),
                    summary.threadId(),
                    summary.account(),
                    summary.sender(),
                    summary.recipients(),
                    summary.subject(),
                    summary.date(),
                    summary.unread(),
                    summary.snippet(),
                    body,
                    labels,
                    attachments);
        } catch (GoogleJsonResponseException e) {
            throw translate(e, "fetch message " + messageId);
        } catch (IOException e) {
            throw new GmailProviderUnavailableException("Could not reach Gmail to fetch the message.", e);
        }
    }

    @Override
    public String fetchProfileEmail(String accessToken) {
        Gmail service = buildService(accessToken);
        try {
            Profile profile = service.users().getProfile("me").execute();
            String email = profile.getEmailAddress();
            if (email == null || email.isBlank()) {
                throw new GmailProviderUnavailableException(
                        "Google did not return an email address for the authorized account.", null);
            }
            return email;
        } catch (GoogleJsonResponseException e) {
            throw translate(e, "resolve the connected account's email");
        } catch (IOException e) {
            throw new GmailProviderUnavailableException("Could not reach Gmail to resolve the connected account's email.", e);
        }
    }

    private Gmail buildService(String accessToken) {
        GoogleCredential credential = new GoogleCredential().setAccessToken(accessToken);
        return new Gmail.Builder(httpTransport, JSON_FACTORY, credential).setApplicationName(APPLICATION_NAME).build();
    }

    private static EmailSummary toSummary(Message message, String accountEmail) {
        Map<String, String> headers = headerMap(message.getPayload());
        boolean unread = message.getLabelIds() != null && message.getLabelIds().contains("UNREAD");
        return new EmailSummary(
                message.getId(),
                message.getThreadId() == null ? "" : message.getThreadId(),
                accountEmail,
                senderOrDefault(headers.get("from")),
                recipients(headers),
                subjectOrDefault(headers.get("subject")),
                messageDate(message, headers.get("date")),
                unread,
                message.getSnippet() == null ? "" : message.getSnippet());
    }

    private static Map<String, String> headerMap(MessagePart payload) {
        Map<String, String> result = new LinkedHashMap<>();
        if (payload == null || payload.getHeaders() == null) {
            return result;
        }
        for (MessagePartHeader header : payload.getHeaders()) {
            String name = header.getName() == null ? "" : header.getName().toLowerCase(Locale.ROOT);
            if (!name.isEmpty()) {
                result.putIfAbsent(name, header.getValue() == null ? "" : header.getValue());
            }
        }
        return result;
    }

    private static String senderOrDefault(String fromHeader) {
        String decoded = decodeAddressList(fromHeader);
        return decoded.isEmpty() ? "(unknown sender)" : decoded;
    }

    private static String subjectOrDefault(String subjectHeader) {
        String decoded = decodeText(subjectHeader);
        return decoded.isEmpty() ? "(no subject)" : decoded;
    }

    private static List<String> recipients(Map<String, String> headers) {
        List<String> recipients = new ArrayList<>();
        for (String field : List.of("to", "cc", "bcc")) {
            String value = headers.get(field);
            if (value == null || value.isBlank()) {
                continue;
            }
            for (InternetAddress address : parseAddresses(value)) {
                String personal = address.getPersonal();
                String email = address.getAddress();
                if (email == null || email.isBlank()) {
                    continue;
                }
                recipients.add(personal != null && !personal.isBlank() ? personal + " <" + email + ">" : email);
            }
        }
        return recipients;
    }

    private static String decodeAddressList(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return "";
        }
        List<InternetAddress> addresses = parseAddresses(headerValue);
        if (addresses.isEmpty()) {
            return decodeText(headerValue);
        }
        InternetAddress first = addresses.get(0);
        String personal = first.getPersonal();
        String email = first.getAddress();
        if (personal != null && !personal.isBlank()) {
            return email != null ? personal + " <" + email + ">" : personal;
        }
        return email != null ? email : decodeText(headerValue);
    }

    private static List<InternetAddress> parseAddresses(String headerValue) {
        try {
            InternetAddress[] parsed = InternetAddress.parseHeader(headerValue, false);
            return parsed == null ? List.of() : List.of(parsed);
        } catch (AddressException e) {
            return List.of();
        }
    }

    private static String decodeText(String value) {
        if (value == null) {
            return "";
        }
        try {
            return jakarta.mail.internet.MimeUtility.decodeText(value).strip();
        } catch (UnsupportedEncodingException e) {
            return value.strip();
        }
    }

    private static Instant messageDate(Message message, String dateHeader) {
        Long internalDate = message.getInternalDate();
        if (internalDate != null) {
            return Instant.ofEpochMilli(internalDate);
        }
        if (dateHeader != null && !dateHeader.isBlank()) {
            try {
                return java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
                        .parse(dateHeader.trim(), java.time.ZonedDateTime::from)
                        .toInstant();
            } catch (RuntimeException ignored) {
                // fall through to epoch below
            }
        }
        return Instant.EPOCH;
    }

    private static String extractBody(MessagePart payload) {
        List<String> plainParts = new ArrayList<>();
        List<String> htmlParts = new ArrayList<>();
        for (MessagePart part : walkParts(payload)) {
            if (part.getFilename() != null && !part.getFilename().isBlank()) {
                continue; // an attachment, not a body part
            }
            String mimeType = part.getMimeType() == null ? "" : part.getMimeType().toLowerCase(Locale.ROOT);
            if (!mimeType.equals("text/plain") && !mimeType.equals("text/html")) {
                continue;
            }
            String text = decodeTextPart(part);
            if (text.isBlank()) {
                continue;
            }
            if (mimeType.equals("text/plain")) {
                plainParts.add(text);
            } else {
                htmlParts.add(text);
            }
        }
        if (!plainParts.isEmpty()) {
            return String.join("\n\n", plainParts.stream().map(String::strip).filter(s -> !s.isEmpty()).toList());
        }
        if (!htmlParts.isEmpty()) {
            return HtmlTextExtractor.extractText(String.join("\n", htmlParts));
        }
        return "";
    }

    private static String decodeTextPart(MessagePart part) {
        MessagePartBody body = part.getBody();
        if (body == null || body.getData() == null) {
            return ""; // inline data only for V1 - a text part stored solely as a referenced attachment is skipped
        }
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(padBase64Url(body.getData()));
        } catch (IllegalArgumentException e) {
            return "";
        }
        String charset = partCharset(part);
        try {
            return new String(decoded, charset);
        } catch (java.io.UnsupportedEncodingException | java.nio.charset.UnsupportedCharsetException e) {
            return new String(decoded, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static String partCharset(MessagePart part) {
        if (part.getHeaders() == null) {
            return "UTF-8";
        }
        for (MessagePartHeader header : part.getHeaders()) {
            if (header.getName() != null && header.getName().equalsIgnoreCase("content-type") && header.getValue() != null) {
                Matcher matcher = CHARSET_PATTERN.matcher(header.getValue());
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        return "UTF-8";
    }

    private static List<Attachment> extractAttachments(MessagePart payload) {
        List<Attachment> attachments = new ArrayList<>();
        for (MessagePart part : walkParts(payload)) {
            String filename = part.getFilename();
            if (filename == null || filename.isBlank()) {
                continue;
            }
            MessagePartBody body = part.getBody();
            attachments.add(
                    new Attachment(
                            body == null ? null : body.getAttachmentId(),
                            filename,
                            part.getMimeType() == null ? "application/octet-stream" : part.getMimeType(),
                            body == null || body.getSize() == null ? 0 : body.getSize()));
        }
        return attachments;
    }

    private static List<MessagePart> walkParts(MessagePart payload) {
        List<MessagePart> all = new ArrayList<>();
        Deque<MessagePart> queue = new ArrayDeque<>();
        queue.add(payload);
        while (!queue.isEmpty()) {
            MessagePart current = queue.poll();
            all.add(current);
            if (current.getParts() != null) {
                queue.addAll(current.getParts());
            }
        }
        return all;
    }

    private static String padBase64Url(String value) {
        int remainder = value.length() % 4;
        return remainder == 0 ? value : value + "=".repeat(4 - remainder);
    }

    private static RuntimeException translate(GoogleJsonResponseException e, String action) {
        int status = e.getStatusCode();
        if (status == 401 || status == 403) {
            return new GmailPermissionDeniedException("Gmail denied permission to " + action + ".");
        }
        return new GmailProviderUnavailableException("Gmail failed to " + action + " (HTTP " + status + ").", e);
    }

    private static HttpTransport newTrustedTransport() {
        try {
            return GoogleNetHttpTransport.newTrustedTransport();
        } catch (GeneralSecurityException | IOException e) {
            return new NetHttpTransport();
        }
    }
}
