package com.cead.meeting;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the Meeting Knowledge Assistant SaaS backend. No local desktop mode exists for
 * this product - every deployment target is {@code com.cead.meeting.lambda}'s thin handlers,
 * bootstrapped with {@code WebApplicationType.NONE} (see {@code MeetingLambdaContext}); this class
 * exists only as the component-scan root, matching how lusha-service/mailchimp-service structure
 * their own equivalent classes.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MeetingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeetingServiceApplication.class, args);
    }
}
