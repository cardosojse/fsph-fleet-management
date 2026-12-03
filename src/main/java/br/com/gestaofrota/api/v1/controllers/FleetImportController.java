package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.application.imports.*;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/fleet-imports")
@PreAuthorize("hasRole('ADMIN')")
public class FleetImportController {
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final FleetImportService imports;
    private final FleetWorkbook workbook;

    public FleetImportController(FleetImportService imports, FleetWorkbook workbook) {
        this.imports = imports; this.workbook = workbook;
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
        return imports.list();
    }

    private static ResponseEntity<byte[]> download(String name, byte[] data) {
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .body(data);
    }

}
