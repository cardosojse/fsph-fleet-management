package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.dtos.requests.CreateDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverLicenseRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverLicenseResponse;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.application.services.DriverLicenseService;
import br.com.gestaofrota.application.services.DriverService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverDocumentResponse;
import br.com.gestaofrota.application.services.DriverRegistrationService;
import br.com.gestaofrota.application.services.DriverDocumentService;
import org.springframework.http.*;
import org.springframework.web.multipart.MultipartFile;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/drivers")
public class DriverController {

    private final DriverService drivers;
    private final DriverRegistrationService registration;
    private final DriverDocumentService documents;
    private final DriverLicenseService licenses;

    public DriverController(DriverService drivers, DriverLicenseService licenses, DriverRegistrationService registration, DriverDocumentService documents) {
        this.registration = registration;
        this.documents = documents;
        this.drivers = drivers;
        this.licenses = licenses;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverResponse> list() {
        return drivers.list().stream().map(DriverResponse::from).toList();
    }

    @GetMapping("/candidates")
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public List<DriverCandidate> candidates() {
        return drivers.candidates().stream().map(u -> new DriverCandidate(u.getId(), u.getName())).toList();
    }
    public record DriverCandidate(UUID id, String name) {}

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public DriverResponse find(@PathVariable UUID id) {
        return DriverResponse.from(drivers.find(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverResponse> create(@Valid @RequestBody CreateDriverRequest request) {
        DriverResponse result = DriverResponse.from(drivers.create(request.userId()));
        return ResponseEntity.created(URI.create("/api/v1/drivers/" + result.id())).body(result);
    }

    @PostMapping(value="/registration", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverResponse> register(
            @Valid @RequestPart("data") RegisterDriverRequest request,
            @RequestPart(value="cnh", required=false) MultipartFile cnh,
            @RequestPart(value="documents", required=false) MultipartFile[] files) {
        var result=DriverResponse.from(registration.register(request, cnh, files));
        return ResponseEntity.created(URI.create("/api/v1/drivers/"+result.id())).body(result);
    }

    @GetMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverDocumentResponse> documents(@PathVariable UUID id) {
        return documents.list(id).stream().map(DriverDocumentResponse::from).toList();
    }

    @PostMapping(value="/{id}/documents", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverDocumentResponse> upload(@PathVariable UUID id,
            @RequestParam(required=false) UUID licenseId, @RequestPart("file") MultipartFile file) {
        var result=DriverDocumentResponse.from(documents.upload(id, licenseId, file));
        return ResponseEntity.created(URI.create("/api/v1/drivers/"+id+"/documents/"+result.id())).body(result);
    }

    @GetMapping("/{id}/documents/{documentId}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, @PathVariable UUID documentId) {
        var file=documents.find(id, documentId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(file.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.getFilename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(file.getContent());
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
}