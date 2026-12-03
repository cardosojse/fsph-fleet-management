package br.com.gestaofrota;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FleetImportMigrationTests extends PostgresIntegrationTest {
    @Test
    void version31PreservesPublishedVersion30RowsAndChecksums() {
        String schema = "import_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(jdbcUrl(), databaseUsername(), databasePassword())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration")
                .target("30").cleanDisabled(true).load().migrate();
        var source = new DriverManagerDataSource(jdbcUrl(), databaseUsername(), databasePassword());
        var properties = new java.util.Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        var jdbc = new JdbcTemplate(source);
        UUID sector = UUID.randomUUID(), user = UUID.randomUUID();
        jdbc.update("INSERT INTO sectors(id,name) VALUES(?, 'Import preserved sector')", sector);
        jdbc.update("INSERT INTO users(id,sector_id,name,email,password_hash,role) VALUES(?,?,'Existing driver','preserved@import.test','same-hash','MOTORISTA')", user, sector);
        jdbc.update("INSERT INTO drivers(id,user_id) VALUES(?,?)", UUID.randomUUID(), user);
        jdbc.update("INSERT INTO vehicles(id,plate,model,capacity,usage_type,current_odometer_km) VALUES(?,'IMP0031','Preserved',5,'Transporte',900)", UUID.randomUUID());
        var before = new LinkedHashMap<String, Object>();
        for (String table : jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = ? AND tablename <> 'flyway_schema_history' ORDER BY tablename", String.class, schema)) {
            before.put(table, jdbc.queryForList("SELECT to_jsonb(t)::text AS row FROM " + table + " t ORDER BY 1"));
        }
        var history = jdbc.queryForList("SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank");
        Flyway current = Flyway.configure().dataSource(jdbcUrl(), databaseUsername(), databasePassword())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").target("31").cleanDisabled(true).load();
        assertThat(current.migrate().migrationsExecuted).isEqualTo(1);
        current.validate();
        assertThat(current.info().current().getVersion().toString()).isEqualTo("31");
        before.forEach((table, rows) -> assertThat(jdbc.queryForList("SELECT to_jsonb(t)::text AS row FROM " + table + " t ORDER BY 1")).as(table).isEqualTo(rows));
        assertThat(jdbc.queryForList("SELECT version,script,checksum,success FROM flyway_schema_history WHERE version IS NULL OR version::int <= 30 ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fleet_import_runs", Integer.class)).isZero();
    }
}
