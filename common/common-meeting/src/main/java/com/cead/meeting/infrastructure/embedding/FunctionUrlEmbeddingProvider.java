package com.cead.meeting.infrastructure.embedding;

import com.cead.meeting.application.port.EmbeddingProvider;
import com.cead.meeting.infrastructure.aws.SigV4HttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;

/**
 * Calls the embedding-service Lambda's Function URL (AuthType=AWS_IAM, never public) instead of
 * knowledge-mcp's local-dev-only plain-HTTP call to embedding-service - same {@code /embed}
 * contract and exact same model (intfloat/multilingual-e5-base, docs/knowledge/
 * current-rag-discovery.md), reached over a SigV4-signed request instead of an unauthenticated
 * one. {@code mode} selects the text-prefix convention the model was indexed/queried with
 * originally ("query: " vs "passage: ").
 */
public class FunctionUrlEmbeddingProvider implements EmbeddingProvider {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SIGNING_SERVICE_NAME = "lambda";

    private final URI functionUrl;
    private final SigV4HttpClient httpClient;

    public FunctionUrlEmbeddingProvider(String functionUrl, String region) {
        this(functionUrl, region, DefaultCredentialsProvider.create());
    }

    FunctionUrlEmbeddingProvider(String functionUrl, String region, AwsCredentialsProvider credentialsProvider) {
        // embedding-service/app/main.py defines its route at POST /embed, not the Function URL's
        // bare root - confirmed live: every call was reaching the app (past the IAM/SigV4 layer)
        // but getting FastAPI's own 404 {"detail":"Not Found"} until this path was appended.
        this.functionUrl = URI.create(trimTrailingSlash(functionUrl) + "/embed");
        this.httpClient = new SigV4HttpClient(region, credentialsProvider);
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Override
    public float[] embedQuery(String question) {
        return embed(question, "query");
    }

    @Override
    public float[] embedPassage(String chunkText) {
        return embed(chunkText, "passage");
    }

    private float[] embed(String text, String mode) {
        try {
            // "question" - not "text" - matches embedding-service/app/main.py's EmbedRequest field
            // name exactly, since knowledge-retrieval-service's own HttpQueryEmbeddingProvider
            // (the pre-existing local-mode caller) already sends that field name and must keep
            // working unchanged; "mode" is the only additive field this caller adds.
            String bodyJson = MAPPER.writeValueAsString(Map.of("question", text, "mode", mode));
            HttpResponse<String> response = httpClient.post(functionUrl, SIGNING_SERVICE_NAME, bodyJson);
            if (response.statusCode() != 200) {
                throw new EmbeddingProviderException(
                        "embedding-service returned " + response.statusCode() + ": " + response.body());
            }
            return parseVector(response.body());
        } catch (java.io.IOException e) {
            throw new EmbeddingProviderException("Failed to parse embedding-service response", e);
        }
    }

    private static float[] parseVector(String responseBody) throws java.io.IOException {
        JsonNode vectorNode = MAPPER.readTree(responseBody).path("vector");
        List<Float> values = new ArrayList<>(vectorNode.size());
        vectorNode.forEach(v -> values.add((float) v.asDouble()));
        float[] result = new float[values.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = values.get(i);
        }
        return result;
    }

    public static class EmbeddingProviderException extends RuntimeException {
        public EmbeddingProviderException(String message) {
            super(message);
        }

        public EmbeddingProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
