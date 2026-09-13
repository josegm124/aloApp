package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.cead.gmail.application.DisconnectGmailAccountUseCase;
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
import com.cead.platform.support.InMemorySecretStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DisconnectGmailAccountLambdaHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-09-13T00:00:00Z"), ZoneOffset.UTC);
    private final InMemoryEntitlementRepository entitlements = new InMemoryEntitlementRepository();
    private final EntitlementChecker entitlementChecker = new EntitlementChecker(entitlements);
    private final InMemoryAuditRepository audit = new InMemoryAuditRepository();
    private final InMemoryIntegrationMetadataRepository integrations = new InMemoryIntegrationMetadataRepository();
    private final InMemorySecretStore secrets = new InMemorySecretStore();
    private final DisconnectGmailAccountLambdaHandler handler =
            new DisconnectGmailAccountLambdaHandler(new DisconnectGmailAccountUseCase(integrations, secrets), entitlementChecker, audit, clock);

    private APIGatewayProxyRequestEvent eventFor(String userId, String accountId) {
        var requestContext = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        requestContext.setAuthorizer(Map.of("userId", userId));
        return new APIGatewayProxyRequestEvent().withRequestContext(requestContext).withPathParameters(Map.of("accountId", accountId));
    }

    @Test
    void disconnectsOnlyTheNamedAccount() {
        UserId userId = UserId.generate();
        entitlements.save(new Entitlement(userId, "GMAIL", EntitlementStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref-a", IntegrationStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(userId, GmailIntegrationId.forEmail("b@example.com"), "GMAIL", "b@example.com", "ref-b", IntegrationStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(userId.value(), "a@example.com"), null);

        assertThat(response.getStatusCode()).isEqualTo(200);
        assertThat(integrations.find(userId, GmailIntegrationId.forEmail("a@example.com"))).isEmpty();
        assertThat(integrations.find(userId, GmailIntegrationId.forEmail("b@example.com"))).isPresent();
    }

    @Test
    void anotherUsersAccountCannotBeDisconnected() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        entitlements.save(new Entitlement(intruder, "GMAIL", EntitlementStatus.ACTIVE));
        integrations.save(new IntegrationMetadata(owner, GmailIntegrationId.forEmail("a@example.com"), "GMAIL", "a@example.com", "ref-a", IntegrationStatus.ACTIVE));

        APIGatewayProxyResponseEvent response = handler.handleRequest(eventFor(intruder.value(), "a@example.com"), null);

        assertThat(response.getStatusCode()).isEqualTo(404);
        assertThat(integrations.find(owner, GmailIntegrationId.forEmail("a@example.com"))).isPresent();
    }
}
