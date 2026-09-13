package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.prospect.application.lusha.saas.GetLushaCreditUsageUseCase;
import com.cead.prospect.application.lusha.saas.QuoteContactRevealUseCase;
import com.cead.prospect.application.lusha.saas.RevealContactsUseCase;
import com.cead.prospect.application.lusha.saas.SearchContactsUseCase;
import com.cead.prospect.application.port.LushaClient;
import com.cead.prospect.saas.SaasLushaSecretProvider;
import org.junit.jupiter.api.Test;

/**
 * The one test that actually exercises {@link LushaLambdaContext#get()} - the real bootstrap path
 * {@code new LushaSearchLambdaHandler()} etc. use in production - rather than the manually wired
 * dependencies every other test in this package uses for speed and isolation. Proves the
 * package-scoped {@code PlatformBeansConfig} (common-platform's entitlement/usage/integration/
 * secret beans, but not F001/F002's auth stack) actually resolves without throwing, and that the
 * {@code @Profile("saas")} + {@code @Primary} swap to {@link SaasLushaSecretProvider} took effect.
 */
class LushaLambdaContextTest {

    @Test
    void bootstrapsEveryBeanTheHandlersNeed() {
        var context = LushaLambdaContext.get();

        assertThat(context.getBean(SearchContactsUseCase.class)).isNotNull();
        assertThat(context.getBean(GetLushaCreditUsageUseCase.class)).isNotNull();
        assertThat(context.getBean(QuoteContactRevealUseCase.class)).isNotNull();
        assertThat(context.getBean(RevealContactsUseCase.class)).isNotNull();
        assertThat(context.getBean(LushaClient.class)).isNotNull();
        assertThat(context.getBean(EntitlementChecker.class)).isNotNull();
        assertThat(context.getBean(UsageChecker.class)).isNotNull();
        assertThat(context.getBean(AuditRepository.class)).isNotNull();
        assertThat(context.getBean(com.cead.prospect.application.port.SecretProvider.class))
                .isInstanceOf(SaasLushaSecretProvider.class);
    }
}
