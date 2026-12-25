package com.oms.infrastructure.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class FlywayMigrationIT {

    private static final String NOT_NULL_VIOLATION = "23502";

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @BeforeEach
    void cleanSchema() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .cleanDisabled(false)
                .load()
                .clean();
    }

    @Test
    @DisplayName("V3 backfills a missing updated_at with created_at, then rejects new NULLs")
    void v3_backfillsMissingUpdatedAtAndMakesItRequired() throws SQLException {
        migrateTo("2");
        UUID orderId = UUID.randomUUID();
        LocalDateTime createdAt = LocalDateTime.of(2024, 1, 15, 10, 30);
        try (Connection connection = postgres.createConnection("");
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO orders (id, customer_name, status, total_amount, created_at) "
                             + "VALUES (?, 'Jane Doe', 'DELIVERED', 10.00, ?)")) {
            insert.setObject(1, orderId);
            insert.setObject(2, createdAt);
            insert.executeUpdate();
        }

        migrateTo("latest");

        try (Connection connection = postgres.createConnection("");
             PreparedStatement select = connection.prepareStatement(
                     "SELECT updated_at FROM orders WHERE id = ?")) {
            select.setObject(1, orderId);
            try (ResultSet row = select.executeQuery()) {
                assertThat(row.next()).isTrue();
                assertThat(row.getObject("updated_at", LocalDateTime.class)).isEqualTo(createdAt);
            }
        }

        try (Connection connection = postgres.createConnection("");
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO orders (id, customer_name, status, total_amount, created_at, updated_at) "
                             + "VALUES (?, 'John Smith', 'PENDING', 10.00, now(), NULL)")) {
            insert.setObject(1, UUID.randomUUID());
            assertThatThrownBy(insert::executeUpdate)
                    .isInstanceOfSatisfying(SQLException.class,
                            e -> assertThat(e.getSQLState()).isEqualTo(NOT_NULL_VIOLATION));
        }
    }

    @Test
    @DisplayName("V5 starts existing orders, and inserts that do not set a version, at version 0")
    void v5_startsOrdersAtVersionZero() throws SQLException {
        migrateTo("4");
        insertOrderWithoutVersion(UUID.randomUUID());

        migrateTo("latest");
        insertOrderWithoutVersion(UUID.randomUUID());

        try (Connection connection = postgres.createConnection("");
             PreparedStatement select = connection.prepareStatement(
                     "SELECT count(*) FROM orders WHERE version = 0");
             ResultSet row = select.executeQuery()) {
            assertThat(row.next()).isTrue();
            assertThat(row.getLong(1)).isEqualTo(2);
        }
    }

    private static void insertOrderWithoutVersion(UUID orderId) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO orders (id, customer_name, status, total_amount, created_at, updated_at) "
                             + "VALUES (?, 'Jane Doe', 'PENDING', 10.00, now(), now())")) {
            insert.setObject(1, orderId);
            insert.executeUpdate();
        }
    }

    private static void migrateTo(String targetVersion) {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .target(targetVersion)
                .load()
                .migrate();
    }
}
