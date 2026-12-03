package br.com.gestaofrota;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MainReleaseMigrationTests extends PostgresIntegrationTest {
    @Test
    void upgradesOperationalVersion33PreservingEveryExistingTableAndPrivateContent() throws Exception {
        String schema = "main_release_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(jdbcUrl(), databaseUsername(), databasePassword())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration")
                .target("33").cleanDisabled(true).load().migrate();
        var source = new DriverManagerDataSource(jdbcUrl(), databaseUsername(), databasePassword());
        var properties = new java.util.Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        var jdbc = new JdbcTemplate(source);
        UUID sector = UUID.randomUUID(), user = UUID.randomUUID(), driver = UUID.randomUUID();
        UUID document = UUID.randomUUID();
        byte[] content = "%PDF-1.4\nPublished private driver document\n%%EOF".getBytes(StandardCharsets.UTF_8);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        jdbc.update("INSERT INTO sectors(id,name) VALUES(?, 'Published main release sector')", sector);
        jdbc.update("INSERT INTO users(id,sector_id,name,email,password_hash,role) VALUES(?,?,'Published driver','main-release@example.test','same-hash','MOTORISTA')", user, sector);
        jdbc.update("INSERT INTO drivers(id,user_id,cpf,phone,employee_number) VALUES(?,?,'52998224725','85999999999','MAIN-33')", driver, user);
        jdbc.update("INSERT INTO driver_licenses(driver_id,license_number,category,issued_on,expires_on,status) VALUES(?,'MAIN-33-CNH','D',DATE '2026-01-01',DATE '2030-01-01','ACTIVE')", driver);
        jdbc.update("INSERT INTO vehicles(id,plate,model,capacity,usage_type,current_odometer_km) VALUES(?,'MAIN033','Preserved van',8,'Transporte',4321)", UUID.randomUUID());
        jdbc.update("INSERT INTO driver_documents(id,driver_id,type,filename,content_type,size_bytes,sha256,revision,uploaded_by) VALUES(?,?,'CNH','cnh.pdf','application/pdf',?,?,1,?)", document, driver, content.length, sha, user);
        jdbc.update("INSERT INTO driver_document_contents(document_id,file_content) VALUES(?,?)", document, content);
        jdbc.update("INSERT INTO fleet_import_runs(file_sha256,actor_user_id,vehicle_count,driver_count) VALUES(?,?,1,1)", "a".repeat(64), user);
        jdbc.update("DELETE FROM role_permissions WHERE role = 'EMPLOYEE' AND permission <> 'SECTORS_READ'");
        var before = new LinkedHashMap<String, Object>();
        for (String table : jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = ? AND tablename <> 'flyway_schema_history' ORDER BY tablename", String.class, schema)) {
            before.put(table, rows(jdbc, table));
        }
        var history = jdbc.queryForList("SELECT version,script,checksum,success FROM flyway_schema_history ORDER BY installed_rank");

        Flyway current = Flyway.configure().dataSource(jdbcUrl(), databaseUsername(), databasePassword())
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").cleanDisabled(true).load();
        assertThat(current.migrate().migrationsExecuted).isEqualTo(2);
        current.validate();
        assertThat(current.info().current().getVersion().toString()).isEqualTo("35");
        before.forEach((table, rows) -> assertThat(rows(jdbc, table)).as(table).isEqualTo(rows));
        assertThat(jdbc.queryForList("SELECT version,script,checksum,success FROM flyway_schema_history WHERE version IS NULL OR version::int <= 33 ORDER BY installed_rank")).isEqualTo(history);
        assertThat(jdbc.queryForObject("SELECT file_content FROM driver_document_contents WHERE document_id = ?", byte[].class, document)).isEqualTo(content);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_snapshots", Integer.class)).isZero();
        assertThat(jdbc.queryForMap("SELECT year,fuel_type,category,notes FROM vehicles WHERE plate = 'MAIN033'"))
                .containsEntry("year", null).containsEntry("fuel_type", null).containsEntry("category", null).containsEntry("notes", null);
    }

    private Object rows(JdbcTemplate jdbc, String table) {
        String projection = table.equals("vehicles")
                ? "(to_jsonb(t) - 'year' - 'fuel_type' - 'category' - 'notes')" : "to_jsonb(t)";
        return jdbc.queryForList("SELECT " + projection + "::text AS row FROM " + table + " t ORDER BY 1");
    }
}
