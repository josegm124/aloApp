package com.cead.gmail.infrastructure.google;

/** The Google Cloud OAuth client's own id/secret - platform-wide (one per aloApp deployment), never per-user. Stored in Secrets Manager, never logged. */
record GoogleOAuthClientCredentials(String clientId, String clientSecret) {}
