package com.cvp.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cvp.app.audit.AuditService;
import com.cvp.app.tenancy.TenantHolder;
import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

/** Raw SQL as the application role: proves isolation does not depend on application code. */
@SpringBootTest
class DatabaseSecurityIT extends PostgresTestBase {
    @Autowired AuditService audit;
    @Autowired TransactionTemplate tx;

    static UUID tenant(Connection owner) throws SQLException {
        UUID id = UUID.randomUUID();
        try (var ps = owner.prepareStatement("INSERT INTO tenant (id, code, name, bank_type, environment) VALUES (?, ?, 'T', 'UCB', 'SANDBOX')")) {
            ps.setObject(1, id);
            ps.setString(2, "T" + id.toString().substring(0, 8));
            ps.executeUpdate();
        }
        return id;
    }

    static void bind(Connection c, UUID tenant) throws SQLException {
        try (var ps = c.prepareStatement("SELECT set_config('app.tenant_id', ?, false)")) {
            ps.setString(1, tenant == null ? "" : tenant.toString());
            ps.execute();
        }
    }

    static int count(Connection c, String table) throws SQLException {
        try (var rs = c.createStatement().executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void rlsIsolatesTenantsForAppRole() throws Exception {
        UUID a, b;
        try (Connection o = owner()) {
            a = tenant(o);
            b = tenant(o);
        }
        try (Connection c = app()) {
            bind(c, a);
            try (var ps = c.prepareStatement("INSERT INTO applicant (id, tenant_id, full_name_enc, created_by) VALUES (?, ?, '\\x01', 't')")) {
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, a);
                ps.executeUpdate();
            }
            assertThat(count(c, "applicant")).isEqualTo(1);
            bind(c, b);
            assertThat(count(c, "applicant")).isZero();
            bind(c, null);
            assertThat(count(c, "applicant")).isZero();

            // Writing another tenant's id while bound to b violates WITH CHECK.
            bind(c, b);
            assertThatThrownBy(() -> {
                try (var ps = c.prepareStatement("INSERT INTO applicant (id, tenant_id, full_name_enc, created_by) VALUES (?, ?, '\\x01', 't')")) {
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, a);
                    ps.executeUpdate();
                }
            }).hasMessageContaining("row-level security");
        }
    }

    @Test
    void appRoleCannotBypassOrEscalate() throws Exception {
        try (Connection c = app(); var rs = c.createStatement().executeQuery(
                "SELECT rolbypassrls, rolsuper FROM pg_roles WHERE rolname = current_user")) {
            rs.next();
            assertThat(rs.getBoolean(1)).isFalse();
            assertThat(rs.getBoolean(2)).isFalse();
            assertThatThrownBy(() -> c.createStatement().execute("ALTER TABLE applicant DISABLE ROW LEVEL SECURITY"))
                    .hasMessageContaining("must be owner");
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE tenant SET status = 'SUSPENDED'"))
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE applicant SET pan_bidx = 'x'"))
                    .hasMessageContaining("permission denied");
        }
    }

    @Test
    void auditLogIsAppendOnlyAndTamperEvident() throws Exception {
        UUID t;
        try (Connection o = owner()) {
            t = tenant(o);
        }
        var ctx = new TenantContext(new TenantId(t), "tester", DeploymentEnvironment.SANDBOX);
        TenantHolder.runAs(ctx, () -> tx.execute(s -> {
            for (int i = 0; i < 5; i++) audit.append("TEST_EVENT", "test", i, Map.of("i", i));
            return null;
        }));
        assertThat(TenantHolder.runAs(ctx, audit::verify).intact()).isTrue();

        // PII in details is refused outright.
        assertThatThrownBy(() -> TenantHolder.runAs(ctx, () -> tx.execute(s ->
                audit.append("BAD", "test", 1, Map.of("note", "pan ABCDE1234F")))))
                .isInstanceOf(IllegalArgumentException.class);

        try (Connection c = app()) {
            bind(c, t);
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE audit_event SET action = 'X'")).hasMessageContaining("permission denied");
            assertThatThrownBy(() -> c.createStatement().execute("DELETE FROM audit_event")).hasMessageContaining("permission denied");
        }
        try (Connection o = owner()) {
            // Even the owner is stopped by the trigger...
            assertThatThrownBy(() -> o.createStatement().execute("UPDATE audit_event SET action = 'X' WHERE tenant_id = '" + t + "'"))
                    .hasMessageContaining("append-only");
            // ...and if a superuser disables it and edits a row, verification finds the break.
            o.createStatement().execute("ALTER TABLE audit_event DISABLE TRIGGER audit_no_update");
            o.createStatement().execute("UPDATE audit_event SET details_canonical = '{\"i\":99}' WHERE tenant_id = '" + t + "' AND seq = 3");
            o.createStatement().execute("ALTER TABLE audit_event ENABLE TRIGGER audit_no_update");
        }
        var result = TenantHolder.runAs(ctx, audit::verify);
        assertThat(result.intact()).isFalse();
        assertThat(result.firstBrokenSeq()).isEqualTo(3L);
    }

    @Test
    void consentIsImmutableExceptWithdrawal() throws Exception {
        UUID t, applicant = UUID.randomUUID(), consent = UUID.randomUUID();
        try (Connection o = owner()) {
            t = tenant(o);
        }
        try (Connection c = app()) {
            bind(c, t);
            c.createStatement().execute("INSERT INTO applicant (id, tenant_id, full_name_enc, created_by) VALUES ('" + applicant + "', '" + t + "', '\\x01', 't')");
            c.createStatement().execute("""
                    INSERT INTO consent (id, tenant_id, applicant_id, purposes, data_sources, notice_version, language, channel,
                                         captured_by, captured_at, valid_until, artefact_hash)
                    VALUES ('%s', '%s', '%s', '{CREDIT_APPRAISAL}', '{BUREAU}', 'v1', 'en', 'OTP', 't', now(), now() + interval '1 day', '%s')"""
                    .formatted(consent, t, applicant, "b".repeat(64)));
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE consent SET valid_until = now() + interval '10 years'"))
                    .hasMessageContaining("permission denied");
            assertThatThrownBy(() -> c.createStatement().execute("DELETE FROM consent")).hasMessageContaining("permission denied");
            c.createStatement().execute("UPDATE consent SET withdrawn_at = now(), withdrawn_by = 't'");
            assertThatThrownBy(() -> c.createStatement().execute("UPDATE consent SET withdrawn_at = now(), withdrawn_by = 'u'"))
                    .hasMessageContaining("already withdrawn");
        }
    }
}
