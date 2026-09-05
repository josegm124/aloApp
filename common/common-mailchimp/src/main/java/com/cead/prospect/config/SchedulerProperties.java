package com.cead.prospect.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Mailchimp daily export schedule.
 *
 * <p>The cron expression and time zone are external configuration, never constants in the job. Set
 * {@code enabled: false} to turn the job off without touching code.
 *
 * <p>There is deliberately no Lusha equivalent: Lusha consumes credits and is on-demand only.
 *
 * @param cron a Spring 6-field cron expression, e.g. {@code 0 30 7 * * MON-FRI}
 * @param zone IANA time zone the cron is evaluated in, e.g. {@code America/Mexico_City}
 * @param deduplicateBy strategy the scheduled run applies; {@code NONE} exports everything
 */
@ConfigurationProperties(prefix = "app.scheduler.mailchimp")
public record SchedulerProperties(boolean enabled, String cron, String zone, String deduplicateBy) {

    public SchedulerProperties {
        cron = (cron == null || cron.isBlank()) ? "0 0 7 * * *" : cron;
        zone = (zone == null || zone.isBlank()) ? "America/Mexico_City" : zone;
        deduplicateBy = (deduplicateBy == null || deduplicateBy.isBlank()) ? "NONE" : deduplicateBy;
    }
}
