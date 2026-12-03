package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.application.reports.ReportGenerationService;
import br.com.gestaofrota.application.reports.ReportValidator;
import br.com.gestaofrota.application.reports.SvoOperationsReportService;
import br.com.gestaofrota.application.reports.SvoFleetPanelsReportService;
import br.com.gestaofrota.application.reports.SvoOperationsReportService.Period;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.reports.ReportData;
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
import br.com.gestaofrota.application.reports.ReportRequestContext;
import java.util.List;
import java.util.Set;
import br.com.gestaofrota.domain.enums.Permission;
import static br.com.gestaofrota.domain.enums.Permission.*;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping({"/api/v1/reports/svo", "/api/v1/reports/fleet"})
public class SvoOperationsReportController {
    private static final String REQUESTS = "hasAnyAuthority('SVO_REQUESTS_READ', 'TRIP_REQUESTS_READ')";
    private static final String TRIPS = "hasAuthority('TRIPS_READ') and !hasRole('MOTORISTA')";
    private static final String TRIAGE = "hasAuthority('SVO_REQUESTS_READ') or (hasAuthority('TRIP_REQUESTS_READ') and " + TRIPS + ")";
    private static final String ONGOING = TRIPS + " and hasAuthority('VEHICLES_READ')"
            + " and hasAuthority('DRIVERS_READ') and hasAuthority('SECTORS_READ')";
    private static final String FUELINGS = "hasAuthority('FUELINGS_READ')";
    private static final String MAINTENANCE = "hasAuthority('MAINTENANCES_READ')";
    private static final Duration RETENTION = Duration.ofMinutes(30);

    private final SvoOperationsReportService queries;
    private final br.com.gestaofrota.application.reports.SvoRequestReportService svo;
    private final SvoFleetPanelsReportService fleetPanels;
    private final ReportGenerationService generator;
    private final ReportValidator validator;
    private final ReportSnapshotStore snapshots;

    public SvoOperationsReportController(SvoOperationsReportService queries, SvoFleetPanelsReportService fleetPanels,
                                         ReportGenerationService generator,
                                         ReportValidator validator, ReportSnapshotStore snapshots, br.com.gestaofrota.application.reports.SvoRequestReportService svo) {
        this.svo=svo;
        this.snapshots = snapshots;
        this.queries = queries;
        this.fleetPanels = fleetPanels;
        this.generator = generator;
        this.validator = validator;
    }

    @GetMapping("/triage")
    @PreAuthorize(TRIAGE)
    public ResponseEntity<View> triage(@AuthenticationPrincipal AuthenticatedUser user,
                                       @RequestParam(defaultValue = "auto") String source) {
        boolean svoSource = useSvoSource("triage", user, source);
        return store("triage", user, svoSource ? svo.triage(Instant.now()) : queries.triage(),
                svoSource ? Set.of(SVO_REQUESTS_READ) : required("triage"));
    }

    @GetMapping("/daily-requests")
    @PreAuthorize(REQUESTS)
    public ResponseEntity<View> daily(@AuthenticationPrincipal AuthenticatedUser user,
                                      @RequestParam(defaultValue = "auto") String source) {
        boolean svoSource = useSvoSource("daily-requests", user, source);
        return store("daily-requests", user, svoSource ? svo.daily(Instant.now()) : queries.daily(),
                svoSource ? Set.of(SVO_REQUESTS_READ) : required("daily-requests"));
    }

    @GetMapping("/ongoing-trips")
    @PreAuthorize(ONGOING)
    public ResponseEntity<View> ongoing(@AuthenticationPrincipal AuthenticatedUser user,
                                        @RequestParam(defaultValue = "today") Period period,
                                        @RequestParam(required = false) UUID sectorId) {
        return store("ongoing-trips", user, queries.ongoing(period, sectorId));
    }

    @GetMapping("/vehicle-consumption")
    @PreAuthorize(FUELINGS)
    public ResponseEntity<View> consumption(@AuthenticationPrincipal AuthenticatedUser user) {
        return store("vehicle-consumption", user, fleetPanels.consumption());
    }

    @GetMapping("/recent-fuelings")
    @PreAuthorize(FUELINGS)
    public ResponseEntity<View> recentFuelings(@AuthenticationPrincipal AuthenticatedUser user) {
        return store("recent-fuelings", user, fleetPanels.recentFuelings());
    }

    @GetMapping("/maintenance-alerts")
    @PreAuthorize(MAINTENANCE)
    public ResponseEntity<View> maintenanceAlerts(@AuthenticationPrincipal AuthenticatedUser user) {
        return store("maintenance-alerts", user, fleetPanels.maintenanceAlerts());
    }

    @GetMapping("/{kind:triage|daily-requests|ongoing-trips|vehicle-consumption|recent-fuelings|maintenance-alerts}/{format:pdf|excel}")
    @PreAuthorize("(#kind == 'triage' and (" + TRIAGE + ")) or (#kind == 'daily-requests' and (" + REQUESTS
            + ")) or (#kind == 'ongoing-trips' and (" + ONGOING + "))"
            + " or ((#kind == 'vehicle-consumption' or #kind == 'recent-fuelings') and (" + FUELINGS + "))"
            + " or (#kind == 'maintenance-alerts' and (" + MAINTENANCE + "))")
    public ResponseEntity<byte[]> download(@PathVariable String kind, @PathVariable String format,
                                            @RequestParam UUID snapshotId,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        if (fleetAlias() && !canReadFleet(kind, user)) {
            throw new AccessDeniedException("Sem permissão para consultar esta fonte de relatório");
        }
        Snapshot snapshot;
        snapshot = snapshots.get(ReportRequestContext.namespace("svo-operations"), snapshotId, Snapshot.class);
        if (snapshot == null || snapshot.expired() || !snapshot.owner.equals(user.id())
                || !Objects.equals(snapshot.sector, user.sectorId()) || !snapshot.kind.equals(kind)
                || !user.permissions().containsAll(snapshot.required)
                || (snapshot.required.contains(TRIPS_READ) && user.role() == UserRole.MOTORISTA)) {
            throw new ResourceNotFoundException("Consulta de relatório", snapshotId);
        }
        boolean pdf = format.equals("pdf");
        return ResponseEntity.ok()
                .contentType(pdf ? MediaType.APPLICATION_PDF
                        : MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(kind + (pdf ? ".pdf" : ".xlsx")).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(generator.generate(snapshot.data, pdf ? ReportFormat.PDF : ReportFormat.EXCEL));
    }

    private ResponseEntity<View> store(String kind, AuthenticatedUser user, ReportData data) {
        return store(kind, user, data, required(kind));
    }

    private ResponseEntity<View> store(String kind, AuthenticatedUser user, ReportData data, Set<Permission> permissions) {
        data = ReportRequestContext.apply(data);
        validator.validate(data, ReportFormat.PDF);
        validator.validate(data, ReportFormat.EXCEL);
        var id = UUID.randomUUID();
        snapshots.put(ReportRequestContext.namespace("svo-operations"), id, new Snapshot(user.id(), user.sectorId(), kind, data, permissions, Instant.now().plus(RETENTION)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new View(id, data.title(),
                data.header().referenceAt(), data.header().referenceLabel(), data.source(), data.columns(), data.rows()));
    }

    private boolean useSvoSource(String kind, AuthenticatedUser user, String source) {
        if (!Set.of("auto", "fleet", "svo").contains(source)) {
            throw new InvalidRequestException("Fonte de relatório inválida. Use auto, fleet ou svo.");
        }
        boolean fleetAllowed = canReadFleet(kind, user);
        if (fleetAlias()) {
            if (!fleetAllowed) throw new AccessDeniedException("Sem permissão para consultar esta fonte de relatório");
            return false;
        }
        boolean svoSource = source.equals("svo") || (source.equals("auto") && !fleetAllowed);
        if ((svoSource && !user.permissions().contains(SVO_REQUESTS_READ)) || (!svoSource && !fleetAllowed)) {
            throw new AccessDeniedException("Sem permissão para consultar esta fonte de relatório");
        }
        return svoSource;
    }

    private boolean fleetAlias() {
        return ReportRequestContext.namespace("svo-operations").endsWith(":fleet");
    }

    private boolean canReadFleet(String kind, AuthenticatedUser user) {
        return user.permissions().containsAll(required(kind))
                && (!required(kind).contains(TRIPS_READ) || user.role() != UserRole.MOTORISTA);
    }

    private Set<Permission> required(String kind) {
        return switch (kind) {
            case "triage" -> Set.of(TRIP_REQUESTS_READ, TRIPS_READ);
            case "daily-requests" -> Set.of(TRIP_REQUESTS_READ);
            case "ongoing-trips" -> Set.of(TRIPS_READ, VEHICLES_READ, DRIVERS_READ, SECTORS_READ);
            case "maintenance-alerts" -> Set.of(MAINTENANCES_READ);
            default -> Set.of(FUELINGS_READ);
        };
    }

    public record View(UUID snapshotId, String title, Instant referenceAt, String referenceLabel, String context,
                       List<String> columns, List<List<String>> rows) {}

    private record Snapshot(UUID owner, UUID sector, String kind, ReportData data, Set<Permission> required, Instant expiresAt) {
        boolean expired() { return !Instant.now().isBefore(expiresAt); }
    }
}
