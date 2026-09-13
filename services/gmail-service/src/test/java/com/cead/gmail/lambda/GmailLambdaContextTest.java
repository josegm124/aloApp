package com.cead.gmail.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.gmail.application.ConnectGmailAccountUseCase;
import com.cead.gmail.application.GetEmailUseCase;
import com.cead.gmail.application.ListConnectedAccountsUseCase;
import com.cead.gmail.application.ListEmailsUseCase;
import com.cead.gmail.application.SearchEmailsUseCase;
import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import org.junit.jupiter.api.Test;

/**
 * The one test that actually exercises {@link GmailLambdaContext#get()} - the real bootstrap path
 * every Gmail Lambda handler's public no-arg constructor uses in production - rather than the
 * manually-wired dependencies every other test in this package uses for speed and isolation.
 */
class GmailLambdaContextTest {

    @Test
    void bootstrapsEveryBeanTheHandlersNeed() {
        var context = GmailLambdaContext.get();

        assertThat(context.getBean(ListConnectedAccountsUseCase.class)).isNotNull();
        assertThat(context.getBean(ListEmailsUseCase.class)).isNotNull();
        assertThat(context.getBean(GetEmailUseCase.class)).isNotNull();
        assertThat(context.getBean(SearchEmailsUseCase.class)).isNotNull();
        assertThat(context.getBean(ConnectGmailAccountUseCase.class)).isNotNull();
        assertThat(context.getBean(EntitlementChecker.class)).isNotNull();
        assertThat(context.getBean(UsageChecker.class)).isNotNull();
        assertThat(context.getBean(AuditRepository.class)).isNotNull();
    }
}
