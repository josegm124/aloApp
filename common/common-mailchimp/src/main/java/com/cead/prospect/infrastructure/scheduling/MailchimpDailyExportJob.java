package com.cead.prospect.infrastructure.scheduling;

import com.cead.prospect.application.mailchimp.ExportMailchimpCampaignsUseCase;
import com.cead.prospect.application.mailchimp.MailchimpExportCommand;
import com.cead.prospect.application.mailchimp.MailchimpExportResult;
import com.cead.prospect.config.SchedulerProperties;
import com.cead.prospect.domain.dedup.DeduplicationField;
import com.cead.prospect.domain.execution.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the Mailchimp export on a schedule.
 *
 * <p>This class contains no business logic whatsoever — it exists to translate a cron tick into the
 * very same {@link ExportMailchimpCampaignsUseCase} call the HTTP endpoint makes. That is the whole
 * point: a scheduled report and an on-demand report can never produce different results, because
 * only one implementation exists.
 *
 * <p>Three deliberate properties:
 *
 * <ul>
 *   <li><b>The schedule is configuration.</b> {@code app.scheduler.mailchimp.cron} and
 *       {@code .zone} are resolved from the environment; no time is hard-coded here.
 *   <li><b>It can be switched off</b> with {@code app.scheduler.mailchimp.enabled=false}, which
 *       removes the bean entirely rather than leaving a job that silently does nothing.
 *   <li><b>It never throws.</b> A failure is logged and the next tick still fires. An exception
 *       escaping a scheduled method would be swallowed by the framework anyway, so it is handled
 *       here where the context can be recorded properly.
 * </ul>
 *
 * <p>There is no Lusha equivalent of this class, and there must not be: Lusha operations spend
 * credits and are on-demand only.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.scheduler.mailchimp",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class MailchimpDailyExportJob {

    private static final Logger log = LoggerFactory.getLogger(MailchimpDailyExportJob.class);

    private final ExportMailchimpCampaignsUseCase useCase;
    private final SchedulerProperties properties;

    public MailchimpDailyExportJob(
            ExportMailchimpCampaignsUseCase useCase, SchedulerProperties properties) {
        this.useCase = useCase;
        this.properties = properties;
    }

    /**
     * Fires per {@code app.scheduler.mailchimp.cron}, evaluated in
     * {@code app.scheduler.mailchimp.zone}.
     *
     * <p>Spring evaluates a cron expression only at its scheduled times, so this never runs at
     * application startup.
     */
    @Scheduled(
            cron = "${app.scheduler.mailchimp.cron}",
            zone = "${app.scheduler.mailchimp.zone}")
    public void exportAllCampaigns() {
        log.info(
                "scheduled Mailchimp export starting cron={} zone={} deduplicateBy={}",
                properties.cron(),
                properties.zone(),
                properties.deduplicateBy());

        try {
            MailchimpExportResult result =
                    useCase.execute(
                            new MailchimpExportCommand(
                                    null,
                                    resolveDeduplicationField(),
                                    null, // fall back to app.mailchimp.include-recipient-activity
                                    "sent",
                                    null,
                                    null,
                                    null,
                                    Operation.MAILCHIMP_SCHEDULED_EXPORT));

            log.info(
                    "scheduled Mailchimp export finished executionId={} status={} campaigns={} filesGenerated={}",
                    result.executionId(),
                    result.status(),
                    result.campaignsExported(),
                    result.files().size());

        } catch (RuntimeException e) {
            // Deliberately swallowed: one bad night (expired key, Mailchimp outage) must not stop
            // tomorrow's run. The full context is already in execution.log and error.log.
            log.error(
                    "scheduled Mailchimp export failed and will be retried at the next scheduled"
                            + " time: {}",
                    e.getMessage(),
                    e);
        }
    }

    /**
     * Reads the configured strategy, falling back to NONE rather than failing the job. A typo in
     * configuration should degrade to "export everything", not silently stop the nightly report.
     */
    private DeduplicationField resolveDeduplicationField() {
        try {
            return DeduplicationField.valueOf(properties.deduplicateBy().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn(
                    "unknown app.scheduler.mailchimp.deduplicate-by='{}', falling back to NONE",
                    properties.deduplicateBy());
            return DeduplicationField.NONE;
        }
    }
}
