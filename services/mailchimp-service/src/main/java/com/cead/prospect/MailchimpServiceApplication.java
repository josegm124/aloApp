package com.cead.prospect;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the Mailchimp backend.
 *
 * <p>Stateless and database-free: data fetched from Mailchimp lives only for the duration of a
 * single execution and is then written to an .xlsx file. Nothing here performs an outbound call
 * on startup — the only automatic activity is the daily export scheduler, at its configured time.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class MailchimpServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MailchimpServiceApplication.class, args);
    }
}
