package br.com.gestaofrota;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DriverUpgradeMigrationTests extends PostgresIntegrationTest {
    @Test
    void upgradesPublishedVersion30WithoutChangingHistoryTripAssignmentsOrCustomPermissions() {
        String schema = "driver_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        assertThat(flyway(schema, "30").migrate().migrationsExecuted).isEqualTo(29);
        JdbcTemplate jdbc = jdbc(schema);
        UUID sector = UUID.randomUUID(), user = UUID.randomUUID(), driver = UUID.randomUUID();
        UUID vehicle = UUID.randomUUID(), route = UUID.randomUUID();
        jdbc.update("INSERT INTO sectors (id, name) VALUES (?, 'Existing driver upgrade sector')", sector);
        jdbc.update("INSERT INTO users (id, sector_id, name, email, password_hash, role) VALUES (?, ?, 'Existing driver', 'driver-upgrade@example.test', 'unchanged-hash', 'MOTORISTA')", user, sector);
        jdbc.update("INSERT INTO drivers (id, user_id) VALUES (?, ?)", driver, user);
        jdbc.update("INSERT INTO driver_licenses (driver_id, license_number, category, issued_on, expires_on, status) VALUES (?, 'LEGACY-CNH', 'B', DATE '2020-01-01', DATE '2025-01-01', 'REPLACED'), (?, 'LEGACY-CNH', 'D', DATE '2025-01-02', DATE '2030-01-02', 'ACTIVE')", driver, driver);
        jdbc.update("INSERT INTO vehicles (id, plate, model, capacity, usage_type, current_odometer_km) VALUES (?, 'DRV0030', 'Existing van', 8, 'Transporte', 123)", vehicle);
        jdbc.update("INSERT INTO routes (id, vehicle_id, driver_id, created_by_user_id, planned_start_at, planned_duration_minutes, planned_return_at) VALUES (?, ?, ?, ?, TIMESTAMPTZ '2026-12-01 12:00:00Z', 60, TIMESTAMPTZ '2026-12-01 13:00:00Z')", route, vehicle, driver, user);
        jdbc.update("DELETE FROM role_permissions WHERE role = 'EMPLOYEE' AND permission <> 'SECTORS_READ'");

        List<String> tables = List.of("sectors", "users", "drivers", "driver_licenses", "vehicles", "routes");
        Map<String, Object> rows = new LinkedHashMap<>();
        for (String table : tables) rows.put(table, rows(jdbc, table));
        var history = jdbc.queryForList("SELECT version, script, checksum, success FROM flyway_schema_history ORDER BY installed_rank");
        var permissions = jdbc.queryForList("SELECT role, permission FROM role_permissions ORDER BY role, permission");

        Flyway upgrade = flyway(schema, null);
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(5);
        upgrade.validate();
        assertThat(upgrade.info().current().getVersion().toString()).isEqualTo("35");
        for (String table : tables) assertThat(rows(jdbc, table)).as(table).isEqualTo(rows.get(table));
        assertThat(jdbc.queryForList("SELECT version, script, checksum, success FROM flyway_schema_history WHERE version IS NULL OR version::int <= 30 ORDER BY installed_rank"))
                .isEqualTo(history);
        assertThat(jdbc.queryForList("SELECT role, permission FROM role_permissions ORDER BY role, permission"))
                .isEqualTo(permissions);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE version = '31'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT cpf, phone, employee_number FROM drivers WHERE id = ?", driver))
                .containsEntry("cpf", null).containsEntry("phone", null).containsEntry("employee_number", null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM driver_documents", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM driver_document_contents", Integer.class)).isZero();
    }

    private Object rows(JdbcTemplate jdbc, String table) {
        String projection = switch (table) {
            case "drivers" -> "(to_jsonb(t) - 'cpf' - 'phone' - 'employee_number')";
            case "vehicles" -> "(to_jsonb(t) - 'year' - 'fuel_type' - 'category' - 'notes')";
            default -> "to_jsonb(t)";
        };
        return jdbc.queryForList("SELECT " + projection + "::text AS row FROM " + table + " t ORDER BY id");
    }

    private Flyway flyway(String schema, String target) {
        var configuration = Flyway.configure().dataSource(jdbcUrl(), databaseUsername(), databasePassword())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").cleanDisabled(true);
        if (target != null) configuration.target(target);
        return configuration.load();
    }

    private JdbcTemplate jdbc(String schema) {
        var source = new DriverManagerDataSource(jdbcUrl(), databaseUsername(), databasePassword());
        var properties = new java.util.Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        return new JdbcTemplate(source);
    }
}
