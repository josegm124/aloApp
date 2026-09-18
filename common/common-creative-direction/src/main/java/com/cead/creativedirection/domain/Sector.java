package com.cead.creativedirection.domain;

/**
 * The three V1 sectors (closed set, per the product spec's own confirmed list). Extensible later
 * by adding a constant here plus a matching entry in {@code creative-sectors-catalog.json} - see
 * this module's README for the exact steps. Deserialized directly from the request's {@code
 * sector} string by Jackson; an unrecognized value fails the request as VALIDATION_ERROR (unlike
 * GCP Terraform's open-ended, gracefully-degrading service catalog, the sector set is a closed V1
 * contract, not something a caller can name outside the list and expect a partial result for).
 */
public enum Sector {
    CYBERSECURITY,
    HEALTH,
    ART_CULTURE
}
