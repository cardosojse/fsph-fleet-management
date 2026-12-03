package br.com.gestaofrota.infra.repositories;
import br.com.gestaofrota.domain.models.DriverDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface DriverDocumentRepository extends JpaRepository<DriverDocument, UUID> {
    List<DriverDocument> findByDriverIdOrderByCreatedAtDesc(UUID driverId);
    Optional<DriverDocument> findByIdAndDriverId(UUID id, UUID driverId);
}
