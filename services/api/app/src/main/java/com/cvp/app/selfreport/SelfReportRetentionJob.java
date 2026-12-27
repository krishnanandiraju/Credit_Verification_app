package com.cvp.app.selfreport;

import com.cvp.app.tenancy.TenantHolder;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Hourly deletion of expired own reports. Safe on several nodes: the updates are idempotent. */
@Component
public class SelfReportRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(SelfReportRetentionJob.class);
    private final JdbcTemplate jdbc;
    private final SelfReportService reports;

    public SelfReportRetentionJob(JdbcTemplate jdbc, SelfReportService reports) {
        this.jdbc = jdbc;
        this.reports = reports;
    }

    @Scheduled(cron = "0 17 * * * *", zone = "UTC")
    public void run() {
        // Suspended tenants too: the deletion duty does not stop with the service.
        List<TenantContext> tenants = jdbc.query("SELECT id, environment FROM tenant WHERE bank_type = 'CONSUMER'",
                (rs, i) -> new TenantContext(TenantId.of(rs.getString(1)), "system:retention", DeploymentEnvironment.valueOf(rs.getString(2))));
        for (TenantContext t : tenants) {
            try {
                int n = TenantHolder.runAs(t, reports::purge);
                if (n > 0) log.info("own-report retention tenant={} wiped={}", t.tenantId(), n);
            } catch (RuntimeException e) {
                log.error("own-report retention failed tenant={} type={}", t.tenantId(), e.getClass().getName());
            }
        }
    }
}
