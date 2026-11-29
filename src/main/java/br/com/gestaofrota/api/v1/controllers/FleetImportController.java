package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.application.imports.*;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/fleet-imports")
@PreAuthorize("hasRole('ADMIN')")
public class FleetImportController {
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final FleetImportService imports;
    private final FleetWorkbook workbook;
    private final JdbcTemplate jdbc;

    public FleetImportController(FleetImportService imports, FleetWorkbook workbook, JdbcTemplate jdbc) {
        this.imports = imports; this.workbook = workbook; this.jdbc = jdbc;
    }

    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return download("modelo-importacao-frota.xlsx", workbook.template());
    }

    @PostMapping(value = "/validate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportPreview validate(@RequestPart("file") MultipartFile file,
                                  @AuthenticationPrincipal AuthenticatedUser actor) throws IOException {
        return imports.validate(file.getBytes(), actor.id());
    }

    @PostMapping(value = "/report", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> report(@RequestPart("file") MultipartFile file,
                                         @AuthenticationPrincipal AuthenticatedUser actor) throws IOException {
        return download("inconsistencias-importacao.xlsx", workbook.report(imports.validate(file.getBytes(), actor.id()).issues()));
    }

    @PostMapping(value = "/confirm", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportOutcome> confirm(@RequestPart("file") MultipartFile file,
                                                  @RequestPart("validationToken") String token,
                                                  @AuthenticationPrincipal AuthenticatedUser actor) throws IOException {
        ImportOutcome result = imports.confirm(file.getBytes(), actor.id(), token);
        return result.imported() ? ResponseEntity.ok(result) : ResponseEntity.status(HttpStatus.CONFLICT).body(result);
    }

    @GetMapping
    public List<ImportRun> list() {
        return jdbc.query("SELECT id, file_sha256, actor_user_id, imported_at, vehicle_count, driver_count, supplier_count, link_count FROM fleet_import_runs ORDER BY imported_at DESC LIMIT 100",
                (rs, row) -> new ImportRun(rs.getObject("id", UUID.class), rs.getString("file_sha256"),
                        rs.getObject("actor_user_id", UUID.class), rs.getTimestamp("imported_at").toInstant(),
                        rs.getInt("vehicle_count"), rs.getInt("driver_count"), rs.getInt("supplier_count"), rs.getInt("link_count")));
    }

    private static ResponseEntity<byte[]> download(String name, byte[] data) {
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .body(data);
    }

    public record ImportRun(UUID id, String fileSha256, UUID actorUserId, Instant importedAt,
                            int vehicleCount, int driverCount, int supplierCount, int linkCount) { }
}
