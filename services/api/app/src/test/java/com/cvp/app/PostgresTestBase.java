package com.cvp.app;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;
import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** Real Postgres 16. App connects as the least-privilege role; Flyway as the owner. */
@Tag("integration")
public abstract class PostgresTestBase {
    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("cvp").withUsername("cvp_owner").withPassword("owner_test_pw")
            .withCopyFileToContainer(MountableFile.forClasspathResource("init-roles.sql"), "/docker-entrypoint-initdb.d/00-roles.sql");

    static {
        PG.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", PG::getJdbcUrl);
        r.add("spring.datasource.username", () -> "cvp_app_login");
        r.add("spring.datasource.password", () -> "app_test_pw");
        r.add("spring.flyway.url", PG::getJdbcUrl);
        r.add("spring.flyway.user", PG::getUsername);
        r.add("spring.flyway.password", PG::getPassword);
        r.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> "http://localhost:1/never-called");
        r.add("cvp.crypto.dev-master-key", () -> Base64.getEncoder().encodeToString("test-master-key-32-bytes-long!!!".getBytes()));
    }

    protected static Connection owner() throws SQLException {
        return DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
    }

    protected static Connection app() throws SQLException {
        return DriverManager.getConnection(PG.getJdbcUrl(), "cvp_app_login", "app_test_pw");
    }
}
