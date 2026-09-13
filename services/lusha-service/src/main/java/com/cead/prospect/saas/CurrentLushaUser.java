package com.cead.prospect.saas;

/**
 * Carries the authenticated userId (resolved by the Authorizer, propagated by the Lambda handler)
 * to {@link SaasLushaSecretProvider}, which runs several call-stack frames below the handler
 * inside the unchanged {@code LushaHttpClient} and has no other way to know which user's
 * credentials to resolve. Mirrors F003's {@code CurrentMailchimpUser} exactly.
 *
 * <p>Safe under AWS Lambda's execution model: a single container instance processes at most one
 * invocation at a time, even when reused warm across sequential invocations - but the handler MUST
 * always clear this in a {@code finally} block, or a later invocation on the same warm container
 * would see a stale, unrelated user.
 */
public final class CurrentLushaUser {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private CurrentLushaUser() {}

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
