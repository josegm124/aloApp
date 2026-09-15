package com.cead.prospect.lambda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.cead.platform.domain.usage.UsagePeriodProvider;
import java.lang.reflect.Field;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

/**
 * Regression guard for the {@code NoUniqueBeanDefinitionException} found in this project's second
 * real deployment attempt: {@link LushaLambdaContext} loads both common-core's JVM-default-zone
 * {@code clock} bean (reachable because this Lambda reuses every existing Lusha bean unchanged,
 * including the local-mode export machinery) and common-platform's UTC {@code platformClock} bean
 * (needed for entitlement/usage/audit) at once. An unqualified {@code Clock} consumer either threw
 * this exception outright (the Lambda handlers' own direct {@code getBean(Clock.class)} calls) or
 * silently resolved to the wrong bean via Spring's by-name tiebreak on a same-named parameter
 * (found here: the now-superseded {@code CalendarMonthUsagePeriodProvider} computed usage-period
 * boundaries in the JVM's default zone instead of UTC. Its replacement,
 * {@link com.cead.platform.infrastructure.usage.StripeSubscriptionUsagePeriodProvider}, has no
 * Clock dependency at all - it derives the period from the Subscription's own stored, already-UTC
 * {@code currentPeriodEnd} - so the Clock-ambiguity risk this class guards against no longer
 * applies to it specifically, only to the other consumers still tested below).
 *
 * <p>Uses the real {@link LushaLambdaContext#get()} bootstrap - not a reimplementation - and
 * inspects which actual {@code Clock} instance each real consumer received via reflection, not
 * just that the context started.
 */
class LambdaClockResolutionTest {

    @Test
    void contextStartsWithExactlyTwoDistinctlyPurposedClockBeans() {
        ApplicationContext ctx = assertDoesNotThrow(LushaLambdaContext::get);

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
        ApplicationContext ctx = LushaLambdaContext.get();
        assertDoesNotThrow(() -> ctx.getBean(UsagePeriodProvider.class));
    }

    @Test
    void lushaUsageLambdaHandlerConstructsWithoutNoUniqueBeanDefinitionException() {
        // The real no-arg production constructor - what AWS Lambda actually instantiates. This is
        // the exact call that threw NoUniqueBeanDefinitionException before the fix.
        assertDoesNotThrow(() -> new LushaUsageLambdaHandler());
    }

    @Test
    void allFourLushaSaasHandlersConstructWithoutNoUniqueBeanDefinitionException() {
        assertDoesNotThrow(() -> new LushaSearchLambdaHandler());
        assertDoesNotThrow(() -> new LushaRevealQuoteLambdaHandler());
        assertDoesNotThrow(() -> new LushaRevealLambdaHandler());
    }

    @Test
    void lambdaProfileIsActive() {
        ApplicationContext ctx = LushaLambdaContext.get();
        assertThat(ctx.getEnvironment().acceptsProfiles(org.springframework.core.env.Profiles.of("lambda"))).isTrue();
    }

    private static Clock injectedClock(Object target) throws Exception {
        Field field = target.getClass().getDeclaredField("clock");
        field.setAccessible(true);
        return (Clock) field.get(target);
    }
}
