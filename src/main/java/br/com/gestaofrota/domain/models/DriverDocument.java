package br.com.gestaofrota.domain.models;

import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.RecordStatus;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/** Metadata only: the private file is deliberately kept outside this entity. */
@Entity
@Table(name = "driver_documents")
public class DriverDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DriverDocumentType type;

    @Column(nullable = false, length = 180)
    private String filename;

    @Column(name = "content_type", nullable = false, length = 30)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long size;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RecordStatus status = RecordStatus.ACTIVE;

    @Column(name = "revision", nullable = false)
    private int revision;

    @Column(name = "previous_document_id")
    private UUID previousDocumentId;

    @Column(name = "uploaded_by", nullable = false)
    private UUID uploadedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DriverDocument() {}

    public DriverDocument(Driver driver, DriverDocumentType type, String filename, String contentType,
                          long size, String sha256, int revision, UUID previousDocumentId, UUID uploadedBy) {
        this.driver = driver;
        this.type = type;
        this.filename = filename;
        this.contentType = contentType;
        this.size = size;
        this.sha256 = sha256;
        this.revision = revision;
        this.previousDocumentId = previousDocumentId;
        this.uploadedBy = uploadedBy;
    }

    public UUID getId() { return id; }
    public Driver getDriver() { return driver; }
    public DriverDocumentType getType() { return type; }
    public String getFilename() { return filename; }
    public String getContentType() { return contentType; }
    public long getSize() { return size; }
    public String getSha256() { return sha256; }
    public RecordStatus getStatus() { return status; }
    public int getRevision() { return revision; }
    public UUID getPreviousDocumentId() { return previousDocumentId; }
    public UUID getUploadedBy() { return uploadedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void replaced() { status = RecordStatus.REPLACED; }
}
