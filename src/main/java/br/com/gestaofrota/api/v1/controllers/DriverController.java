package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.dtos.requests.CreateDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverLicenseRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateDriverRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverLicenseResponse;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.application.services.DriverLicenseService;
import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverLicense;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/drivers")
public class DriverController {

    private final DriverService drivers;
    private final DriverLicenseService licenses;

    public DriverController(DriverService drivers, DriverLicenseService licenses) {
        this.drivers = drivers;
        this.licenses = licenses;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverResponse> list() {
        return responses(drivers.list());
    }

    @GetMapping("/candidates")
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public List<DriverCandidate> candidates() {
        return drivers.candidates().stream().map(user -> new DriverCandidate(user.getId(), user.getName())).toList();
    }

    public record DriverCandidate(UUID id, String name) {}

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public DriverResponse find(@PathVariable UUID id) {
        return DriverResponse.from(drivers.find(id), licenses.current(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverResponse> create(@Valid @RequestBody CreateDriverRequest request) {
        DriverResponse result = DriverResponse.from(drivers.create(request.userId()));
        return ResponseEntity.created(URI.create("/api/v1/drivers/" + result.id())).body(result);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('DRIVERS_WRITE') and hasAuthority('USERS_WRITE')")
    public DriverResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateDriverRequest request) {
        return DriverResponse.from(drivers.update(id, request), licenses.current(id));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        drivers.deactivate(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/licenses")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverLicenseResponse> listLicenses(@PathVariable UUID id) {
        return licenses.list(id).stream().map(DriverLicenseResponse::from).toList();
    }

    @GetMapping("/{id}/licenses/{licenseId}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public DriverLicenseResponse findLicense(@PathVariable UUID id, @PathVariable UUID licenseId) {
        return DriverLicenseResponse.from(licenses.find(id, licenseId));
    }

    @PostMapping("/{id}/licenses")
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverLicenseResponse> registerLicense(
            @PathVariable UUID id, @Valid @RequestBody RegisterDriverLicenseRequest request
    ) {
        DriverLicenseResponse result = DriverLicenseResponse.from(licenses.register(
                id,
                request.licenseNumber(),
                request.category(),
                request.issuedOn(),
                request.expiresOn()
            )
        );

        return ResponseEntity.created(URI.create("/api/v1/drivers/" + id + "/licenses/" + result.id())).body(result);
    }

    @GetMapping("/find/active/{active}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverResponse> findStatus(@PathVariable boolean active) {
        return responses(drivers.findByActive(active));
    }

    @GetMapping("/find/role/{role}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverResponse> findByRole(@PathVariable UserRole role) {
        return responses(drivers.findByRole(role));
    }

    @GetMapping("/find/sector/{sectorId}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverResponse> findBySector(@PathVariable UUID sectorId) {
        return responses(drivers.findBySectorId(sectorId));
    }

    private List<DriverResponse> responses(List<Driver> result) {
        Map<UUID, DriverLicense> current = licenses.currentByDriver(result.stream().map(Driver::getId).toList());
        return result.stream().map(driver -> DriverResponse.from(driver, current.get(driver.getId()))).toList();
    }
}
