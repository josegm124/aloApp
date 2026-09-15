package com.cead.meeting.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.S3Event;
import com.cead.meeting.application.ingestion.IngestDocumentCommand;
import com.cead.meeting.application.ingestion.IngestDocumentUseCase;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * S3 {@code ObjectCreated} trigger (§9) - never fronted by API Gateway, so there is no Authorizer
 * context here. {@code userId}/{@code documentId} instead come from the object key itself
 * ({@code meeting-documents/{userId}/{documentId}/{filename}}, written by
 * {@code S3PresignedUploadUrlIssuer}) - safe because the document record {@link IngestDocumentUseCase}
 * looks up was itself created with that same userId by an entitlement-checked upload request; this
 * Lambda only ever processes a key the system generated, never one a caller can freely choose.
 * Async by construction (S3 event, not a synchronous HTTP request) - exactly what keeps ingestion
 * off the request/response timeout path (§9).
 */
public class MeetingIngestS3EventLambdaHandler implements RequestHandler<S3Event, Void> {

    private static final Logger log = LoggerFactory.getLogger(MeetingIngestS3EventLambdaHandler.class);

    private final IngestDocumentUseCase useCase;

    public MeetingIngestS3EventLambdaHandler() {
        this(new MeetingDependencies().ingestDocumentUseCase);
    }

    MeetingIngestS3EventLambdaHandler(IngestDocumentUseCase useCase) {
        this.useCase = useCase;
    }

    @Override
    public Void handleRequest(S3Event event, Context context) {
        for (S3Event.S3EventNotificationRecord record : event.getRecords()) {
            String key = URLDecoder.decode(record.getS3().getObject().getKey(), StandardCharsets.UTF_8);
            IngestDocumentCommand command = parseCommand(key);
            if (command == null) {
                log.warn("stage=ingest_skip reason=unrecognized_key_shape key={}", key);
                continue;
            }
            useCase.execute(command);
        }
        return null;
    }

    /** @return null if the key doesn't match "meeting-documents/{userId}/{documentId}/{filename}" - never processed as someone's document. */
    private static IngestDocumentCommand parseCommand(String key) {
        String[] parts = key.split("/", 4);
        if (parts.length != 4 || !"meeting-documents".equals(parts[0]) || parts[1].isBlank() || parts[2].isBlank()) {
            return null;
        }
        return new IngestDocumentCommand(parts[1], parts[2]);
    }
}
