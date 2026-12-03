package br.com.gestaofrota.api.v1.dtos.responses;

import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.RecordStatus;
import br.com.gestaofrota.domain.models.DriverDocument;

import java.time.Instant;
import java.util.UUID;

public record DriverDocumentResponse(
        UUID id,
        UUID driverId,
        DriverDocumentType type,
        String filename,
        String contentType,
        long size,
        RecordStatus status,
        int revision,
        UUID previousDocumentId,
        UUID uploadedBy,
        Instant createdAt
) {
    public static DriverDocumentResponse from(DriverDocument document) {
        return new DriverDocumentResponse(document.getId(), document.getDriver().getId(), document.getType(),
                document.getFilename(), document.getContentType(), document.getSize(), document.getStatus(),
                document.getRevision(), document.getPreviousDocumentId(), document.getUploadedBy(), document.getCreatedAt());
    }
}
