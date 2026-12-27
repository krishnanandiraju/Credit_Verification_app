package com.cvp.app.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Off in the migration Job, which has no keys and exits at once. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "cvp.migrate-only", havingValue = "false", matchIfMissing = true)
public class SchedulingConfig {}
