package io.github.alokjaiswal075.ridegrid.identity;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Base for identity-service ITs: one Postgres for the whole run and one shared Spring context. */
@SpringBootTest
public abstract class IdentityIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }
}
