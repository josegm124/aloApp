package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.cead.platform.domain.usage.UsagePeriodProvider;
import com.cead.prospect.application.mailchimp.MailchimpExportDocumentFactory;
import java.lang.reflect.Field;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

/**
 * Regression guard for the {@code NoUniqueBeanDefinitionException} risk confirmed in
 * mailchimp-service by static analysis after it was found live in lusha-service's second real
 * deployment attempt: {@link MailchimpLambdaContext} loads both common-core's JVM-default-zone
 * {@code clock} bean (reachable because this Lambda reuses every existing Mailchimp bean
 * unchanged, including the local-mode export machinery) and common-platform's UTC {@code
 * platformClock} bean (needed for entitlement/usage/audit) at once. An unqualified {@code Clock}
 * consumer either throws this exception outright (the Lambda handlers' own direct {@code
 * getBean(Clock.class)} calls) or silently resolves to the wrong bean via Spring's by-name
 * tiebreak on a same-named parameter (found in lusha-service: the now-superseded
 * {@code CalendarMonthUsagePeriodProvider} computed usage-period boundaries in the JVM's default
 * zone instead of UTC - the same class, shared from common-platform, was used here too. Its
 * replacement, {@link com.cead.platform.infrastructure.usage.StripeSubscriptionUsagePeriodProvider},
 * has no Clock dependency at all - it derives the period from the Subscription's own stored,
 * already-UTC {@code currentPeriodEnd} - so the Clock-ambiguity risk this class guards against no
 * longer applies to it specifically, only to the other consumers still tested below).
 *
 * <p>Uses the real {@link MailchimpLambdaContext#get()} bootstrap - not a reimplementation - and
 * inspects which actual {@code Clock} instance each real consumer received via reflection, not
 * just that the context started.
 */
class LambdaClockResolutionTest {

    @Test
    void contextStartsWithExactlyTwoDistinctlyPurposedClockBeans() {
        ApplicationContext ctx = assertDoesNotThrow(MailchimpLambdaContext::get);

        String[] clockBeanNames = ctx.getBeanNamesForType(Clock.class);
        assertThat(clockBeanNames).containsExactlyInAnyOrder("clock", "platformClock");
    }

    @Test
    void usagePeriodProviderResolvesWithoutError() {
        // StripeSubscriptionUsagePeriodProvider has no Clock dependency at all (it derives the
        // period from the Subscription's own stored, already-UTC currentPeriodEnd) - the Clock-
        // ambiguity risk this test class guards against doesn't apply to it. This just proves the
        // bean resolves cleanly (SubscriptionRepository is satisfiable) as part of the same real
        // bootstrap the other tests here exercise.
        ApplicationContext ctx = MailchimpLambdaContext.get();
        assertDoesNotThrow(() -> ctx.getBean(UsagePeriodProvider.class));
    }

    @Test
    void exportDocumentFactoryResolvesToTheLocalClockNotThePlatformOne() throws Exception {
        ApplicationContext ctx = MailchimpLambdaContext.get();
        Clock clockBean = ctx.getBean("clock", Clock.class);
        Clock platformClockBean = ctx.getBean("platformClock", Clock.class);

        MailchimpExportDocumentFactory docFactory = ctx.getBean(MailchimpExportDocumentFactory.class);
        Clock injected = injectedClock(docFactory);

        assertThat(injected)
                .as("document-generated-date should read in local time, matching pre-existing behavior")
                .isSameAs(clockBean)
                .isNotSameAs(platformClockBean);
    }

    @Test
    void mailchimpExportAndImportLambdaHandlersConstructWithoutNoUniqueBeanDefinitionException() {
        assertDoesNotThrow(() -> new MailchimpExportLambdaHandler());
        assertDoesNotThrow(() -> new MailchimpImportLambdaHandler());
    }

    @Test
    void lambdaProfileIsActive() {
        ApplicationContext ctx = MailchimpLambdaContext.get();
        assertThat(ctx.getEnvironment().acceptsProfiles(org.springframework.core.env.Profiles.of("lambda"))).isTrue();
    }

    private static Clock injectedClock(Object target) throws Exception {
        Field field = target.getClass().getDeclaredField("clock");
        field.setAccessible(true);
        return (Clock) field.get(target);
    }
}
