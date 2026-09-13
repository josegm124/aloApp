package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.platform.application.entitlement.EntitlementChecker;
import com.cead.platform.application.usage.UsageChecker;
import com.cead.platform.domain.audit.AuditRepository;
import com.cead.prospect.application.mailchimp.ExportMailchimpCampaignsUseCase;
import com.cead.prospect.application.workflow.ImportContactsFromFileUseCase;
import com.cead.prospect.saas.SaasMailchimpSecretProvider;
import org.junit.jupiter.api.Test;

/**
 * The one test that actually exercises {@link MailchimpLambdaContext#get()} - the real bootstrap
 * path {@code new MailchimpExportLambdaHandler()} uses in production - rather than the manually
 * wired dependencies every other test in this package uses for speed and isolation. Proves the
 * package-scoped {@code PlatformBeansConfig} (common-platform's entitlement/usage/integration/
 * secret beans, but not F001/F002's auth stack) actually resolves without throwing.
 */
class MailchimpLambdaContextTest {

    @Test
    void bootstrapsEveryBeanTheHandlersNeed() {
        var context = MailchimpLambdaContext.get();

        assertThat(context.getBean(ExportMailchimpCampaignsUseCase.class)).isNotNull();
        assertThat(context.getBean(ImportContactsFromFileUseCase.class)).isNotNull();
        assertThat(context.getBean(EntitlementChecker.class)).isNotNull();
        assertThat(context.getBean(UsageChecker.class)).isNotNull();
        assertThat(context.getBean(AuditRepository.class)).isNotNull();
        // Confirms the @Profile("saas") + @Primary swap actually took effect.
        assertThat(context.getBean(com.cead.prospect.application.port.SecretProvider.class))
                .isInstanceOf(SaasMailchimpSecretProvider.class);
    }
}
