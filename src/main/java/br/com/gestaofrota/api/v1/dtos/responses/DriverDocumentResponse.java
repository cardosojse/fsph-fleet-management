package br.com.gestaofrota.api.v1.dtos.responses;
import br.com.gestaofrota.domain.models.DriverDocument;
import java.time.Instant;
import java.util.UUID;
public record DriverDocumentResponse(UUID id, UUID driverId, UUID licenseId, String filename,
                                     String contentType, long size, Instant createdAt) {
    public static DriverDocumentResponse from(DriverDocument d) {
        return new DriverDocumentResponse(d.getId(), d.getDriverId(), d.getLicenseId(), d.getFilename(),
                d.getContentType(), d.getContent().length, d.getCreatedAt());
    }
}
