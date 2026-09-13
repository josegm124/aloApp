package com.cead.prospect.domain.model.lusha;

/**
 * What pool of Lusha credits a reported balance actually draws from.
 *
 * <p>Lusha credentials can be scoped several different ways depending on the account/team/plan in
 * use - a whole account's shared pool, a per-user limit, or a per-API-key limit - and the account
 * usage response does not always say which. {@link #UNKNOWN} is a first-class, expected value:
 * never inferred or guessed when the provider response does not identify the scope itself.
 */
public enum CreditScope {
    ACCOUNT_SHARED_POOL,
    USER_LIMIT,
    API_KEY_LIMIT,
    UNKNOWN
}
