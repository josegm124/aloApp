package com.cead.prospect.saas;

/**
 * Carries the authenticated userId (resolved by the Authorizer, propagated by the Lambda handler)
 * to {@link SaasMailchimpSecretProvider}, which runs several call-stack frames below the handler
 * inside the unchanged {@code MailchimpCredentialsResolver}/{@code MailchimpHttpClient} chain and
 * has no other way to know which user's credentials to resolve.
 *
 * <p>Safe under AWS Lambda's execution model: a single container instance processes at most one
 * invocation at a time, even when reused warm across sequential invocations - but the handler MUST
 * always clear this in a {@code finally} block, or a later invocation on the same warm container
 * would see a stale, unrelated user.
 *
 * <p><b>{@link InheritableThreadLocal}, not a plain {@link ThreadLocal}</b> - deliberately, since
 * F003's {@code ExportMailchimpCampaignsUseCase} processes campaigns concurrently on its own
 * short-lived worker pool (created fresh and fully shut down within one {@code execute()} call,
 * never reused across invocations - see that class). A plain {@code ThreadLocal} set only on the
 * Lambda's own invocation thread is invisible to those workers, so any per-campaign call that
 * needs SaaS credentials (i.e. every concurrently-processed campaign) saw {@link #get()} return
 * {@code null} and failed with an unrelated {@code IllegalStateException} - not the intended
 * domain "not configured" signal, and not caught by the use case's
 * {@code catch (ProspectAutomationException e)} guards, so it surfaced as a generic
 * {@code INTERNAL_ERROR} instead of {@code INTEGRATION_NOT_CONFIGURED}. {@code
 * InheritableThreadLocal} copies the calling thread's value into each worker thread at the moment
 * that thread is created - which happens on this class's own thread, after {@link #set} has
 * already run - so this is a correctness fix, not a broadening of the class's original safety
 * contract: a fresh worker pool per invocation, matching a fresh {@code set()}/{@code clear()} per
 * invocation, means no cross-invocation leakage risk on a warm container either.
 */
public final class CurrentMailchimpUser {

    private static final ThreadLocal<String> CURRENT = new InheritableThreadLocal<>();

    private CurrentMailchimpUser() {}

    public static void set(String userId) {
        CURRENT.set(userId);
    }

    public static String get() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
