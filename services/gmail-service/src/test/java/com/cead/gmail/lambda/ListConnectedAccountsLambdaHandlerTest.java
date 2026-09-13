package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.ListConnectedAccountsUseCase;
import com.cead.gmail.domain.GmailIntegrationId;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.integration.IntegrationMetadata;
import com.cead.platform.domain.integration.IntegrationStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryAuditRepository;
import com.cead.platform.support.InMemoryEntitlementRepository;
import com.cead.platform.support.InMemoryIntegrationMetadataRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ListConnectedAccountsLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final ListConnectedAccountsLambdaHandler handler =
            new ListConnectedAccountsLambdaHandler(new ListConnectedAccountsUseCase(integrations), entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext);
    }

    @Test
    void listsTheCallersOwnConnectedAccountsOnly() {
        UserId userId = UserId.generate();
        UserId otherUser = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref-a", IntegrationStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(otherUser, GmailIntegrationId.forEmail("b@example.com"), "GMAIL", "b@example.com", "ref-b", IntegrationStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value()), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(response.getBody()).contains("a@example.com").doesNotContain("b@example.com");
    }

    @Test
    void missingEntitlementReturns403() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(UserId.generate().value()), null);

        assertThat(response.getStatusCode()).isEqualTo(403);
    }
}
