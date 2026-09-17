package com.cead.platform.application.billing;

import com.cead.platform.domain.billing.InvalidRedirectUrlException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Closes a real open-redirect gap: Checkout's {@code successUrl}/{@code cancelUrl} and Portal's
 * {@code returnUrl} are client-supplied and, until this, were passed straight to Stripe with no
 * validation - Stripe redirects the browser there verbatim after checkout/portal completes.
 * Environment-driven (never hardcoded), same "no vendor/business data baked into code" rule as
 * {@link StripeProductCatalog}'s Price ids. Fails closed: an empty allowlist (unconfigured)
 * rejects every redirect rather than silently allowing any origin through.
 *
 * <p>Release hardening (2026): the original check was {@code url.startsWith(allowedOrigin)} on
 * raw strings - exploitable by suffix/subdomain confusion (an allowed origin
 * {@code https://app.example.com} matches the ATTACKER-controlled
 * {@code https://app.example.com.evil.com/...} under a naive prefix check, since that string
 * genuinely starts with the allowed one) and does nothing at all against
 * {@code javascript:}/{@code data:} schemes or protocol-relative ({@code //evil.example}) URLs,
 * which never even reach the prefix comparison meaningfully. Fixed to parse both the candidate
 * and every configured allowed origin with {@link URI} and compare the normalized
 * {@code scheme://host[:port]} triple for EXACT equality - never a prefix/suffix/substring match.
 */
public class AllowedRedirectOrigins {

    private final Set<String> allowedOrigins;

    public AllowedRedirectOrigins(Set<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins.stream().map(AllowedRedirectOrigins::normalizeConfiguredOrigin).collect(Collectors.toUnmodifiableSet());
    }

    /** @throws InvalidRedirectUrlException if {@code url}'s origin isn't exactly one of the configured allowed origins. */
    public void require(String url) {
        String origin = originOf(url);
        if (origin == null || !allowedOrigins.contains(origin)) {
            throw new InvalidRedirectUrlException();
        }
    }

    /**
     * The candidate's normalized origin, or null if it isn't a safely-redirectable absolute
     * http(s) URL. Deliberately rejects (returns null) rather than best-effort-resolves:
     * - no scheme or no host (relative URLs, protocol-relative {@code //host} URLs, bare
     *   {@code javascript:...}/{@code data:...} payloads with no authority component)
     * - any scheme other than {@code http}/{@code https} ({@code javascript:}, {@code data:}, ...)
     * - a userinfo component ({@code https://trusted.example@evil.example/} - browsers navigate to
     *   {@code evil.example}, the host after {@code @}, not the userinfo before it)
     * - malformed URIs
     */
    private static String originOf(String url) {
        if (url == null) {
            return null;
        }
        URI uri;
        try {
            // Only scheme/authority ever factor into the origin decision below - the query and
            // fragment are discarded before parsing so a literal, RFC-3986-illegal placeholder a
            // caller puts there (e.g. Stripe's own documented success_url pattern,
            // "?session_id={CHECKOUT_SESSION_ID}" - unencoded '{'/'}') can never cause a false
            // rejection. This never weakens the check itself: stripping happens before any
            // scheme/host/port/userinfo is read, so a bypass attempt hidden in the query (e.g.
            // "https://evil.example/?redirect=https://app.example.com") is judged purely on
            // evil.example, exactly as before.
            uri = new URI(stripQueryAndFragment(url));
        } catch (URISyntaxException e) {
            return null;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (scheme == null || host == null) {
            return null;
        }
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return null;
        }
        if (uri.getRawUserInfo() != null) {
            return null;
        }
        return origin(scheme, host, uri.getPort());
    }

    /** Configured allowlist entries are trusted deploy-time config, not attacker input - normalized the same way for exact comparison, but a malformed entry is a config error, not silently ignored. */
    private static String normalizeConfiguredOrigin(String configuredOrigin) {
        String origin = originOf(configuredOrigin);
        if (origin == null) {
            throw new IllegalArgumentException(
                    "WEB_APP_ALLOWED_ORIGINS entry is not a valid http(s) origin: " + configuredOrigin);
        }
        return origin;
    }

    private static String stripQueryAndFragment(String url) {
        int cut = url.length();
        int query = url.indexOf('?');
        if (query >= 0 && query < cut) {
            cut = query;
        }
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < cut) {
            cut = fragment;
        }
        return url.substring(0, cut);
    }

    private static String origin(String scheme, String host, int port) {
        boolean isDefaultPort = (port == -1) || ("https".equalsIgnoreCase(scheme) && port == 443) || ("http".equalsIgnoreCase(scheme) && port == 80);
        String schemeLower = scheme.toLowerCase(Locale.ROOT);
        String hostLower = host.toLowerCase(Locale.ROOT);
        return isDefaultPort ? schemeLower + "://" + hostLower : schemeLower + "://" + hostLower + ":" + port;
    }
}
