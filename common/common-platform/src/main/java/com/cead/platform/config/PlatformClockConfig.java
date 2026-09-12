package com.cead.platform.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** A single injectable {@link Clock}, so token-expiry logic can be tested with a fixed clock. */
@Configuration
public class PlatformClockConfig {

    @Bean
    public Clock platformClock() {
        return Clock.systemUTC();
    }
}
