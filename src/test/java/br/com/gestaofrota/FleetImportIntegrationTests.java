package br.com.gestaofrota;

import br.com.gestaofrota.application.imports.FleetImportService;
import br.com.gestaofrota.application.imports.FleetWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class FleetImportIntegrationTests extends PostgresIntegrationTest {
    @Autowired FleetWorkbook workbook;
    @Autowired FleetImportService imports;
    @Autowired JdbcTemplate jdbc;

    @Test
    void validationDoesNotWriteAndConfirmationIsIdempotent() throws Exception {
        UUID actor = jdbc.queryForObject("SELECT id FROM users WHERE email = 'admin.test@exemplo.com'", UUID.class);
        String plate = "IM" + UUID.randomUUID().toString().replace("-", "").substring(0, 5).toUpperCase();
        byte[] file = file(plate, null);
        int before = count("fleet_import_runs");
        var preview = imports.validate(file, actor);
        assertThat(preview.canImport()).isTrue();
        assertThat(count("fleet_import_runs")).isEqualTo(before);
        assertThat(countPlate(plate)).isZero();
        var outcome = imports.confirm(file, actor, preview.validationToken());
        assertThat(outcome.imported()).isTrue();
        assertThat(countPlate(plate)).isEqualTo(1);
        assertThat(count("fleet_import_runs")).isEqualTo(before + 1);
        assertThat(imports.confirm(file, actor, preview.validationToken()).imported()).isFalse();
        assertThat(countPlate(plate)).isEqualTo(1);
    }

    @Test
    void failureOnSecondVehicleRollsBackWholeBatch() throws Exception {
        UUID actor = jdbc.queryForObject("SELECT id FROM users WHERE email = 'admin.test@exemplo.com'", UUID.class);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 5).toUpperCase();
        String first = "A" + suffix + "1";
        String second = "B" + suffix + "2";
        byte[] file = file(first, second);
        var preview = imports.validate(file, actor);
        assertThat(preview.canImport()).isTrue();
        int before = count("fleet_import_runs");
        jdbc.execute("CREATE OR REPLACE FUNCTION reject_import_vehicle() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.plate = '" + second + "' THEN RAISE EXCEPTION 'forced import failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_import_vehicle_trigger BEFORE INSERT ON vehicles FOR EACH ROW EXECUTE FUNCTION reject_import_vehicle()");
        try {
            assertThatThrownBy(() -> imports.confirm(file, actor, preview.validationToken())).isInstanceOf(RuntimeException.class);
            assertThat(countPlate(first)).isZero();
            assertThat(countPlate(second)).isZero();
            assertThat(count("fleet_import_runs")).isEqualTo(before);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS reject_import_vehicle_trigger ON vehicles");
            jdbc.execute("DROP FUNCTION IF EXISTS reject_import_vehicle()");
        }
    }

    private int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }
    private int countPlate(String plate) { return jdbc.queryForObject("SELECT count(*) FROM vehicles WHERE plate = ?", Integer.class, plate); }
    private byte[] file(String first, String second) throws Exception {
        try (XSSFWorkbook xlsx = new XSSFWorkbook(new ByteArrayInputStream(workbook.template()));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            vehicleRow(xlsx, 1, first);
            if (second != null) vehicleRow(xlsx, 2, second);
            xlsx.write(out); return out.toByteArray();
        }
    }
    private void vehicleRow(XSSFWorkbook xlsx, int index, String plate) {
        var row = xlsx.getSheet("Veículos").createRow(index);
        row.createCell(0).setCellValue(plate);
        row.createCell(1).setCellValue("Modelo de teste");
        row.createCell(2).setCellValue(5);
        row.createCell(3).setCellValue("ADMINISTRATIVO");
        row.createCell(4).setCellValue(0);
    }
}
