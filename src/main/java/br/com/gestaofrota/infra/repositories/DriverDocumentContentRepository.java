package br.com.gestaofrota.infra.repositories;

import br.com.gestaofrota.domain.models.DriverDocumentContent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DriverDocumentContentRepository extends JpaRepository<DriverDocumentContent, UUID> {}
