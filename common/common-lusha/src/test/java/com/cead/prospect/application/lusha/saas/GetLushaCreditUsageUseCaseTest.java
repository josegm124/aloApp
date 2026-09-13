package com.cead.prospect.application.lusha.saas;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.prospect.domain.model.lusha.CreditScope;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import com.cead.prospect.support.StubLushaClient;
import org.junit.jupiter.api.Test;

class GetLushaCreditUsageUseCaseTest {

    private final StubLushaClient client = new StubLushaClient();
    private final GetLushaCreditUsageUseCase useCase = new GetLushaCreditUsageUseCase(client);

    @Test
    void returnsTheProviderSnapshotUnchanged() {
        client.withCreditsAvailable(948).withCreditsTotal(14411L).withCreditScope(CreditScope.UNKNOWN);

        ProviderCreditUsage usage = useCase.execute();

        assertThat(usage.creditsAvailable()).isEqualTo(948);
        assertThat(usage.creditsTotal()).isEqualTo(14411L);
        assertThat(usage.creditScope()).isEqualTo(CreditScope.UNKNOWN);
    }

    @Test
    void neverInventsACreditScopeTheProviderDidNotReport() {
        // Default stub scope is UNKNOWN - this asserts the use case does not override it.
        ProviderCreditUsage usage = useCase.execute();

        assertThat(usage.creditScope()).isEqualTo(CreditScope.UNKNOWN);
    }
}
