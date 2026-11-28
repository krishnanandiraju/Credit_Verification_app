package com.cvp.app.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * {@code cvp.migrate-only=true}: Flyway runs at startup (as the owner), then the process exits.
 * Used by the Helm pre-upgrade Job so app pods never hold owner credentials.
 */
@Component
@ConditionalOnProperty("cvp.migrate-only")
public class MigrateOnlyRunner implements ApplicationRunner {
    private final ApplicationContext ctx;

    public MigrateOnlyRunner(ApplicationContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void run(ApplicationArguments args) {
        System.exit(SpringApplication.exit(ctx, () -> 0));
    }
}
