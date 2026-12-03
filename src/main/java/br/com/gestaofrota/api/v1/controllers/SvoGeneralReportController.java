package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.application.reports.ReportGenerationService;
import br.com.gestaofrota.application.reports.ReportValidator;
import br.com.gestaofrota.application.reports.SvoGeneralReportService;
import br.com.gestaofrota.application.reports.SvoGeneralReportService.Result;
import br.com.gestaofrota.application.reports.SvoOperationsReportService.Period;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.reports.ReportFormat;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import br.com.gestaofrota.application.reports.ReportSnapshotStore;
import java.util.List;
import java.util.Set;
import br.com.gestaofrota.domain.enums.Permission;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reports/svo/general")
@PreAuthorize("hasAuthority('SVO_REQUESTS_READ') or (!hasRole('MOTORISTA') and hasAuthority('VEHICLES_READ') and hasAuthority('TRIPS_READ')"
        + " and hasAuthority('TRIP_REQUESTS_READ') and hasAuthority('DRIVERS_READ') and hasAuthority('SECTORS_READ')"
        + " and hasAuthority('FUELINGS_READ') and hasAuthority('MAINTENANCES_READ'))")
public class SvoGeneralReportController {
    private static final Set<Permission> LEGACY_READ = Set.of(
            Permission.VEHICLES_READ, Permission.TRIPS_READ,
            Permission.TRIP_REQUESTS_READ, Permission.DRIVERS_READ,
            Permission.SECTORS_READ, Permission.FUELINGS_READ,
            Permission.MAINTENANCES_READ);
    private static final Duration RETENTION = Duration.ofMinutes(30);
    private final SvoGeneralReportService queries;
    private final br.com.gestaofrota.application.reports.SvoRequestReportService svo;
    private final ReportValidator validator;
    private final ReportGenerationService generator;
    private final ReportSnapshotStore snapshots;

    public SvoGeneralReportController(SvoGeneralReportService queries, ReportValidator validator,
                                      ReportGenerationService generator, ReportSnapshotStore snapshots, br.com.gestaofrota.application.reports.SvoRequestReportService svo) {
        this.svo=svo;
        this.snapshots = snapshots;
        this.queries = queries;
        this.validator = validator;
        this.generator = generator;
    }

    @GetMapping
    public ResponseEntity<View> view(@AuthenticationPrincipal AuthenticatedUser user,
                                     @RequestParam(defaultValue = "today") Period period,
                                     @RequestParam(required = false) UUID sectorId,
                                     @RequestParam(defaultValue = "auto") String source) {
        if (!Set.of("auto", "fleet", "svo").contains(source)) {
            throw new InvalidRequestException("Fonte de relatório inválida. Use auto, fleet ou svo.");
        }
        boolean legacyAllowed = user.role() != UserRole.MOTORISTA && user.permissions().containsAll(LEGACY_READ);
        boolean svoSource = source.equals("svo") || (source.equals("auto") && !legacyAllowed);
        if ((svoSource && !user.permissions().contains(Permission.SVO_REQUESTS_READ))
                || (!svoSource && !legacyAllowed)) {
            throw new AccessDeniedException("Sem permissão para consultar esta fonte de relatório");
        }
        // Keep the eight-panel contract used by the deployed frontend when its source permissions are present.
        var result = svoSource ? svo.general() : queries.query(period, sectorId);
        for (var section : result.sections()) {
            validator.validate(section.data(), ReportFormat.PDF);
            validator.validate(section.data(), ReportFormat.EXCEL);
        }
        var id = UUID.randomUUID();
        snapshots.put("svo-general", id, new Snapshot(user.id(), user.sectorId(), result,
                svoSource ? Set.of(Permission.SVO_REQUESTS_READ) : LEGACY_READ, Instant.now().plus(RETENTION)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new View(id, SvoGeneralReportService.TITLE, result.header().referenceAt(),
                        result.header().referenceLabel(), result.sections().stream().map(section -> {
                            var data = section.data();
                            return new SectionView(section.indicator(), data.title(), data.source(), data.columns(), data.rows());
                        }).toList()));
    }

    @GetMapping("/{format:pdf|excel}")
    public ResponseEntity<byte[]> download(@PathVariable String format, @RequestParam UUID snapshotId,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        Snapshot snapshot;
        snapshot = snapshots.get("svo-general", snapshotId, Snapshot.class);
        if (snapshot == null || snapshot.expired() || !snapshot.owner.equals(user.id())
                || !Objects.equals(snapshot.sector, user.sectorId())
                || !user.permissions().containsAll(snapshot.required)
                || (snapshot.required.equals(LEGACY_READ) && user.role() == UserRole.MOTORISTA)) {
            throw new ResourceNotFoundException("Consulta de relatório", snapshotId);
        }
        boolean pdf = format.equals("pdf");
        var sections = snapshot.result.sections().stream().map(SvoGeneralReportService.Section::data).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(pdf ? MediaType.APPLICATION_PDF
                        : MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(pdf ? "svo-geral.pdf" : "svo-geral.xlsx").build().toString())
                .body(generator.generateSections(SvoGeneralReportService.TITLE, sections,
                        pdf ? ReportFormat.PDF : ReportFormat.EXCEL));
    }

    public record View(UUID snapshotId, String title, Instant referenceAt, String referenceLabel,
                       List<SectionView> sections) {}
    public record SectionView(String indicator, String title, String context, List<String> columns,
                              List<List<String>> rows) {}
    private record Snapshot(UUID owner, UUID sector, Result result, Set<Permission> required, Instant expiresAt) {
        boolean expired() { return !Instant.now().isBefore(expiresAt); }
    }
}
