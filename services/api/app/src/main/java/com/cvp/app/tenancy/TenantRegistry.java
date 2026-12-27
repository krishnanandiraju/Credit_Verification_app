package com.cvp.app.tenancy;

import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantId;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class TenantRegistry {
    public record Tenant(TenantId id, String code, DeploymentEnvironment environment, boolean active, String oidcIssuer) {}

    private final JdbcTemplate jdbc;

    public TenantRegistry(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Tenant> find(TenantId id) {
        return jdbc.query("SELECT id, code, environment, status, oidc_issuer FROM tenant WHERE id = ?",
                (rs, i) -> new Tenant(TenantId.of(rs.getString(1)), rs.getString(2),
                        DeploymentEnvironment.valueOf(rs.getString(3)), "ACTIVE".equals(rs.getString(4)), rs.getString(5)),
                id.value()).stream().findFirst();
    }

    /** Sign-in address for a bank's short code; empty unless the bank is active and has its own realm. */
    public Optional<String> issuerForCode(String code) {
        return jdbc.query("SELECT oidc_issuer FROM tenant WHERE upper(code) = upper(?) AND status = 'ACTIVE' AND oidc_issuer IS NOT NULL",
                (rs, i) -> rs.getString(1), code).stream().findFirst();
    }
}
