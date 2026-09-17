package com.cead.platform.application.billing;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.billing.InvalidRedirectUrlException;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Release hardening: {@link AllowedRedirectOrigins} used to compare raw strings with
 * {@code url.startsWith(allowedOrigin)}, exploitable by suffix/subdomain confusion - an allowed
 * origin {@code https://app.example.com} matches the attacker-controlled
 * {@code https://app.example.com.evil.com/...} under a naive prefix check. Fixed to compare
 * parsed, normalized {@code scheme://host[:port]} origins for exact equality.
 */
class AllowedRedirectOriginsTest {

    private static final AllowedRedirectOrigins ORIGINS = new AllowedRedirectOrigins(Set.of("https://app.example.com", "http://localhost:5174"));

    @Test
    void validSameOriginUrlIsAllowed() {
        assertThatCode(() -> ORIGINS.require("https://app.example.com/billing/success?session_id={CHECKOUT_SESSION_ID}")).doesNotThrowAnyException();
    }

    @Test
    void queryStringContentNeverAffectsTheOriginDecisionEitherWay() {
        // The bypass direction (naming an allowed domain in the query of a disallowed origin) is
        // covered by queryStringBypassAttemptIsRejected below; this is the other direction - a
        // disallowed-looking string inside the query of an ALLOWED origin must not cause a false
        // rejection, since only scheme/host/port are ever read.
        assertThatCode(() -> ORIGINS.require("https://app.example.com/success?next=https://evil.example")).doesNotThrowAnyException();
    }

    @Test
    void sameOriginWithNonDefaultPortConfiguredIsAllowed() {
        assertThatCode(() -> ORIGINS.require("http://localhost:5174/account")).doesNotThrowAnyException();
    }

    @Test
    void relativeUrlIsRejectedNoSchemeOrHostToTrust() {
        assertThatThrownBy(() -> ORIGINS.require("/billing/success")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void arbitraryExternalHttpsUrlIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("https://evil.example/phish")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void javascriptSchemeIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("javascript:alert(document.cookie)")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void dataSchemeIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("data:text/html,<script>alert(1)</script>")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void protocolRelativeUrlIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("//evil.example/phish")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void queryStringBypassAttemptIsRejected() {
        // The URL's actual origin is evil.example - a query parameter naming an allowed domain
        // must never influence the decision.
        assertThatThrownBy(() -> ORIGINS.require("https://evil.example/?redirect=https://app.example.com")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void subdomainConfusionSuffixBypassIsRejected() {
        // The exact bypass a naive startsWith(allowedOrigin) check would miss: this string
        // genuinely starts with "https://app.example.com" but its real host is
        // "app.example.com.evil.com", not "app.example.com".
        assertThatThrownBy(() -> ORIGINS.require("https://app.example.com.evil.com/phish")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void malformedUrlIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("https://[not-a-valid-host")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void nullUrlIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require(null)).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void userinfoTrickIsRejected() {
        // Browsers navigate to the host AFTER '@' (evil.example), not the userinfo before it - the
        // string contains the allowed host, but reject on the userinfo component's mere presence
        // rather than try to reason about which host a browser would actually honor.
        assertThatThrownBy(() -> ORIGINS.require("https://app.example.com@evil.example/phish")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void emptyAllowlistRejectsEverythingFailClosed() {
        AllowedRedirectOrigins empty = new AllowedRedirectOrigins(Set.of());
        assertThatThrownBy(() -> empty.require("https://app.example.com/success")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void differentPortIsRejectedEvenOnAnAllowedHost() {
        assertThatThrownBy(() -> ORIGINS.require("https://app.example.com:8443/success")).isInstanceOf(InvalidRedirectUrlException.class);
    }

    @Test
    void httpVsHttpsSchemeMismatchIsRejected() {
        assertThatThrownBy(() -> ORIGINS.require("http://app.example.com/success")).isInstanceOf(InvalidRedirectUrlException.class);
    }
}
