package com.cead.meeting.lambda;

import com.cead.meeting.application.document.DeleteDocumentUseCase;
import com.cead.meeting.application.document.GetDocumentStatusUseCase;
import com.cead.meeting.application.document.ListDocumentsUseCase;
import com.cead.meeting.application.document.RegisterDocumentUploadUseCase;
import com.cead.meeting.application.ingestion.IngestDocumentUseCase;
import com.cead.meeting.application.port.EmbeddingProvider;
import com.cead.meeting.application.port.MeetingLlmClient;
import com.cead.meeting.application.port.OriginalFileStore;
import com.cead.meeting.application.port.UploadUrlIssuer;
import com.cead.meeting.application.port.VectorIndexRepository;
import com.cead.meeting.application.query.AskMeetingQuestionUseCase;
import com.cead.meeting.application.query.RealMeetingPromptBuilder;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import com.cead.meeting.infrastructure.chunk.SimpleTextChunker;
import com.cead.meeting.infrastructure.dynamodb.DynamoDbMeetingDocumentRepository;
import com.cead.meeting.infrastructure.embedding.FunctionUrlEmbeddingProvider;
import com.cead.meeting.infrastructure.extract.CompositeTextExtractor;
import com.cead.meeting.infrastructure.llm.AnthropicMeetingLlmClient;
import com.cead.meeting.infrastructure.opensearch.OpenSearchServerlessVectorIndexRepository;
import com.cead.meeting.infrastructure.s3.S3OriginalFileStore;
import com.cead.meeting.infrastructure.s3.S3PresignedUploadUrlIssuer;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.config.PlatformCatalogAwsProperties;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.platform.domain.billing.SubscriptionRepository;
import com.cead.platform.domain.entitlement.EntitlementRepository;
import com.cead.platform.domain.usage.UsageLimitProvider;
import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.platform.infrastructure.aws.DynamoDbAuditRepository;
import com.cead.platform.infrastructure.aws.DynamoDbEntitlementRepository;
import com.cead.platform.infrastructure.aws.DynamoDbUsageCounterRepository;
import com.cead.platform.infrastructure.billing.DynamoDbSubscriptionRepository;
import com.cead.platform.infrastructure.env.EnvUsageLimitProvider;
import com.cead.platform.infrastructure.usage.StripeSubscriptionUsagePeriodProvider;
import java.net.URI;
import java.time.Clock;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Manual dependency wiring for the Meeting Lambda handlers - no Spring container, same rationale
 * (fast cold start, minimal dependencies) as platform-service's {@code PlatformDependencies},
 * which this class mirrors closely. common-meeting's own classes are plain, framework-agnostic
 * POJOs (unlike common-lusha/common-mailchimp's {@code @Service}-annotated use cases, which lean
 * on Lusha/Mailchimp's local-mode Spring context that Meeting has no equivalent of) - constructed
 * directly here from Lambda environment variables (never hardcoded).
 */
final class MeetingDependencies {

    final EntitlementChecker entitlementChecker;
    final UsageChecker usageChecker;
    final AuditRepository auditRepository;
    final MeetingDocumentRepository documentRepository;
    final RegisterDocumentUploadUseCase registerDocumentUploadUseCase;
    final ListDocumentsUseCase listDocumentsUseCase;
    final GetDocumentStatusUseCase getDocumentStatusUseCase;
    final DeleteDocumentUseCase deleteDocumentUseCase;
    final IngestDocumentUseCase ingestDocumentUseCase;
    final AskMeetingQuestionUseCase askMeetingQuestionUseCase;
    final Clock clock;

    MeetingDependencies() {
        this.clock = Clock.systemUTC();
        String region = System.getenv("AWS_REGION");

        DynamoDbClientBuilder dynamoBuilder = DynamoDbClient.builder().region(Region.of(region));
        String dynamoDbEndpointOverride = System.getenv("DYNAMODB_ENDPOINT_OVERRIDE");
        if (dynamoDbEndpointOverride != null && !dynamoDbEndpointOverride.isBlank()) {
            dynamoBuilder.endpointOverride(URI.create(dynamoDbEndpointOverride));
        }
        DynamoDbClient dynamoDbClient = dynamoBuilder.build();
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder().dynamoDbClient(dynamoDbClient).build();

        PlatformCatalogAwsProperties catalogProperties =
                new PlatformCatalogAwsProperties(
                        System.getenv("ENTITLEMENTS_TABLE_NAME"), null, System.getenv("AUDIT_TABLE_NAME"));
        EntitlementRepository entitlementRepository = new DynamoDbEntitlementRepository(enhancedClient, catalogProperties);
        this.entitlementChecker = new EntitlementChecker(entitlementRepository);
        this.auditRepository = new DynamoDbAuditRepository(enhancedClient, catalogProperties);

        SubscriptionRepository subscriptionRepository =
                new DynamoDbSubscriptionRepository(enhancedClient, System.getenv("SUBSCRIPTIONS_TABLE_NAME"));
        UsageLimitProvider usageLimitProvider = new EnvUsageLimitProvider();
        UsagePeriodProvider usagePeriodProvider = new StripeSubscriptionUsagePeriodProvider(subscriptionRepository);
        this.usageChecker =
                new UsageChecker(new DynamoDbUsageCounterRepository(dynamoDbClient, catalogProperties), usageLimitProvider, usagePeriodProvider);

        this.documentRepository = new DynamoDbMeetingDocumentRepository(enhancedClient, System.getenv("MEETING_DOCUMENTS_TABLE_NAME"));

        S3Client s3Client = S3Client.builder().region(Region.of(region)).build();
        String documentsBucket = System.getenv("MEETING_DOCUMENTS_BUCKET_NAME");
        OriginalFileStore fileStore = new S3OriginalFileStore(s3Client, documentsBucket);
        UploadUrlIssuer uploadUrlIssuer =
                new S3PresignedUploadUrlIssuer(S3Presigner.builder().s3Client(s3Client).region(Region.of(region)).build(), documentsBucket);

        // Each Lambda handler's constructor builds a full MeetingDependencies regardless of which
        // use case it will actually call, but PlatformStack only sets these three ports' env vars
        // on the specific functions that need them (least privilege - see PlatformStack's Meeting
        // data-access-policy comment). Constructing unconditionally here previously crashed every
        // Lambda that didn't have EMBEDDING_FUNCTION_URL set - confirmed live: MeetingListDocuments/
        // MeetingDocumentStatus/MeetingRequestUpload/MeetingDeleteDocument all failed at Lambda
        // INIT with NullPointerException at FunctionUrlEmbeddingProvider's URI.create(null), before
        // handleRequest ever ran. Guarding each port on its own required env var and leaving it
        // null when unconfigured is safe here: the handlers that don't need a given port also never
        // call the use case(s) that would dereference it (e.g. MeetingListDocumentsLambdaHandler
        // only ever touches deps.listDocumentsUseCase).
        EmbeddingProvider embeddingProvider = buildEmbeddingProvider(System.getenv("EMBEDDING_FUNCTION_URL"), region);
        VectorIndexRepository vectorIndex =
                buildVectorIndex(System.getenv("OPENSEARCH_COLLECTION_ENDPOINT"), System.getenv("OPENSEARCH_INDEX_NAME"), region);
        MeetingLlmClient llmClient =
                buildLlmClient(resolveSecretOrEnv("LLM_API_KEY_SECRET_REF", "LLM_API_KEY", region), System.getenv("LLM_MODEL"));

        this.registerDocumentUploadUseCase = new RegisterDocumentUploadUseCase(documentRepository, uploadUrlIssuer, clock);
        this.listDocumentsUseCase = new ListDocumentsUseCase(documentRepository);
        this.getDocumentStatusUseCase = new GetDocumentStatusUseCase(documentRepository);
        this.deleteDocumentUseCase = new DeleteDocumentUseCase(documentRepository, vectorIndex, fileStore);
        this.ingestDocumentUseCase =
                new IngestDocumentUseCase(
                        documentRepository, fileStore, CompositeTextExtractor.withDefaults(), new SimpleTextChunker(), embeddingProvider, vectorIndex, clock);
        this.askMeetingQuestionUseCase =
                new AskMeetingQuestionUseCase(embeddingProvider, vectorIndex, new RealMeetingPromptBuilder(), llmClient);
    }

    /** Same "Secrets Manager ref, or a plain env var for local testing" pattern as platform-service's PlatformDependencies - one real secret mechanism, not a second one invented for the LLM key. */
    private static String resolveSecretOrEnv(String secretRefEnvVar, String plainEnvVar, String region) {
        String secretRef = System.getenv(secretRefEnvVar);
        if (secretRef != null && !secretRef.isBlank()) {
            try (software.amazon.awssdk.services.secretsmanager.SecretsManagerClient client =
                    software.amazon.awssdk.services.secretsmanager.SecretsManagerClient.builder().region(Region.of(region)).build()) {
                return client
                        .getSecretValue(
                                software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest.builder()
                                        .secretId(secretRef)
                                        .build())
                        .secretString();
            }
        }
        String plain = System.getenv(plainEnvVar);
        return (plain == null || plain.isBlank()) ? null : plain;
    }

    /**
     * Package-private (not private) and taking plain String params rather than reading
     * System.getenv() directly, specifically so a unit test can exercise the exact
     * blank-env-var -> null-port guard without mocking environment variables or constructing real
     * AWS SDK clients - see MeetingDependenciesPortWiringTest.
     */
    static EmbeddingProvider buildEmbeddingProvider(String embeddingFunctionUrl, String region) {
        return isBlank(embeddingFunctionUrl) ? null : new FunctionUrlEmbeddingProvider(embeddingFunctionUrl, region);
    }

    static VectorIndexRepository buildVectorIndex(String openSearchCollectionEndpoint, String openSearchIndexName, String region) {
        return isBlank(openSearchCollectionEndpoint)
                ? null
                : new OpenSearchServerlessVectorIndexRepository(openSearchCollectionEndpoint, openSearchIndexName, region);
    }

    static MeetingLlmClient buildLlmClient(String llmApiKey, String llmModel) {
        return isBlank(llmApiKey) ? null : new AnthropicMeetingLlmClient(llmApiKey, llmModel);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
