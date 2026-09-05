package com.cead.prospect.domain.execution;

/** The business operation a single execution represents. Appears verbatim in the logs. */
public enum Operation {
    MAILCHIMP_ALL_CAMPAIGNS_EXPORT,
    MAILCHIMP_SINGLE_CAMPAIGN_EXPORT,
    MAILCHIMP_AUTOMATION_EMAIL_EXPORT,
    MAILCHIMP_SCHEDULED_EXPORT,
    LUSHA_PROSPECT_EXPORT,
    LUSHA_TO_MAILCHIMP_WORKFLOW,
    LUSHA_FILE_TO_MAILCHIMP_IMPORT
}
