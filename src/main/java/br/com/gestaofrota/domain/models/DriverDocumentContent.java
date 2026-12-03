package br.com.gestaofrota.domain.models;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Private, durable PostgreSQL bytea storage; never returned as a JSON resource. */
@Entity
@Table(name = "driver_document_contents")
public class DriverDocumentContent {
    @Id
    @Column(name = "document_id")
    private UUID documentId;

    @JsonIgnore
    @Column(name = "file_content", nullable = false, columnDefinition = "bytea")
    private byte[] content;

    protected DriverDocumentContent() {}

    public DriverDocumentContent(UUID documentId, byte[] content) {
        this.documentId = documentId;
        this.content = content.clone();
    }

    public UUID getDocumentId() { return documentId; }

    @JsonIgnore
    public byte[] getContent() { return content.clone(); }
}
