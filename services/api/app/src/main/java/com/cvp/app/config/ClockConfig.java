package com.cvp.app.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {
    /** UTC; nodes must be NTP-synced (CERT-In requires time sync to NIC/NPL NTP). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
