package br.com.gestaofrota.domain.models;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "driver_documents")
public class DriverDocument {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable=false) private UUID driverId;
    private UUID licenseId;
    @Column(nullable=false, length=255) private String filename;
    @Column(nullable=false, length=100) private String contentType;
    @Column(nullable=false) private byte[] content;
    @CreationTimestamp @Column(nullable=false, updatable=false) private Instant createdAt;
    protected DriverDocument() {}
    public DriverDocument(UUID driverId, UUID licenseId, String filename, String contentType, byte[] content) {
        this.driverId=driverId; this.licenseId=licenseId; this.filename=filename;
        this.contentType=contentType; this.content=content;
    }
    public UUID getId() { return id; }
    public UUID getDriverId() { return driverId; }
    public UUID getLicenseId() { return licenseId; }
    public String getFilename() { return filename; }
    public String getContentType() { return contentType; }
    public byte[] getContent() { return content; }
    public Instant getCreatedAt() { return createdAt; }
}
