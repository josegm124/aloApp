package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.domain.model.lusha.ProviderCreditUsage;
import org.springframework.stereotype.Service;

/**
 * F005's {@code getCreditUsage} capability - a thin, direct pass-through to the provider. Never
 * cached here: the provider's own account-usage response is always the authoritative source (F005
 * planning §13.2 - no DynamoDB credit ledger, no stale-snapshot trust for a spend decision).
 */
@Service
public class GetLushaCreditUsageUseCase {

    private final LushaClient lushaClient;

    public GetLushaCreditUsageUseCase(LushaClient lushaClient) {
        this.lushaClient = lushaClient;
    }

    public ProviderCreditUsage execute() {
        return lushaClient.getCreditUsage();
    }
}
