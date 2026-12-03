package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.dtos.responses.DriverDocumentResponse;
import br.com.gestaofrota.application.services.DriverDocumentService;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.exceptions.UnauthorizedAccessException;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/drivers/{driverId}/documents")
public class DriverDocumentController {
    private final DriverDocumentService documents;

    public DriverDocumentController(DriverDocumentService documents) { this.documents = documents; }

    @GetMapping
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public List<DriverDocumentResponse> list(@PathVariable UUID driverId) {
        return documents.list(driverId).stream().map(DriverDocumentResponse::from).toList();
    }

    @GetMapping("/{documentId}")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public DriverDocumentResponse find(@PathVariable UUID driverId, @PathVariable UUID documentId) {
        return DriverDocumentResponse.from(documents.find(driverId, documentId));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverDocumentResponse> register(@PathVariable UUID driverId,
            @RequestParam DriverDocumentType type, @RequestPart MultipartFile file,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        DriverDocumentResponse result = DriverDocumentResponse.from(documents.register(driverId, type, file, actorId(actor)));
        return ResponseEntity.created(URI.create("/api/v1/drivers/" + driverId + "/documents/" + result.id())).body(result);
    }

    @PutMapping(value = "/{documentId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public DriverDocumentResponse replace(@PathVariable UUID driverId, @PathVariable UUID documentId,
            @RequestPart MultipartFile file, @AuthenticationPrincipal AuthenticatedUser actor) {
        return DriverDocumentResponse.from(documents.replace(driverId, documentId, file, actorId(actor)));
    }

    @GetMapping("/{documentId}/content")
    @PreAuthorize("hasAuthority('DRIVERS_READ')")
    public ResponseEntity<byte[]> download(@PathVariable UUID driverId, @PathVariable UUID documentId) {
        var file = documents.download(driverId, documentId);
        byte[] content = file.content();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(content.length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.EXPIRES, "0")
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .body(content);
    }

    private UUID actorId(AuthenticatedUser actor) {
        if (actor == null) throw new UnauthorizedAccessException();
        return actor.id();
    }
}
