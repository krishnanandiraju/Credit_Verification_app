package com.cvp.app.tenancy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Sets the Postgres GUC {@code app.tenant_id} on every connection checkout from the thread's tenant,
 * or clears it. RLS policies read it, so a connection can never carry a previous request's tenant.
 */
public class TenantBindingDataSource extends DelegatingDataSource {

    public TenantBindingDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return bind(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return bind(super.getConnection(username, password));
    }

    private static Connection bind(Connection c) throws SQLException {
        String tenant = TenantHolder.current().map(t -> t.tenantId().toString()).orElse("");
        try (PreparedStatement ps = c.prepareStatement("SELECT set_config('app.tenant_id', ?, false)")) {
            ps.setString(1, tenant);
            ps.execute();
        } catch (SQLException e) {
            c.close();
            throw e;
        }
        return c;
    }
}
