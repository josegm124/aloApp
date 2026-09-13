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
 */
public final class CurrentMailchimpUser {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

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
