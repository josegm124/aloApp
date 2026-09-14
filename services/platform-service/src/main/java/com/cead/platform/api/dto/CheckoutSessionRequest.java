package com.cead.platform.api.dto;

/** {@code POST /billing/checkout} (C2) - {@code product} is validated server-side against the closed five-product catalog, never trusted for price. */
public record CheckoutSessionRequest(String product, String successUrl, String cancelUrl) {}
