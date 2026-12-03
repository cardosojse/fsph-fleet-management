package br.com.gestaofrota.infra.repositories;

import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.RecordStatus;
import br.com.gestaofrota.domain.models.DriverDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverDocumentRepository extends JpaRepository<DriverDocument, UUID> {
    List<DriverDocument> findByDriverIdOrderByCreatedAtDesc(UUID driverId);
    Optional<DriverDocument> findByIdAndDriverId(UUID id, UUID driverId);
    Optional<DriverDocument> findByDriverIdAndTypeAndStatus(UUID driverId, DriverDocumentType type, RecordStatus status);
}
