package br.com.gestaofrota;

import br.com.gestaofrota.application.services.DriverDocumentService;
import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.Permission;
import br.com.gestaofrota.domain.enums.RecordStatus;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.User;
import br.com.gestaofrota.infra.repositories.DriverDocumentContentRepository;
import br.com.gestaofrota.infra.repositories.DriverDocumentRepository;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class DriverDocumentIntegrationTests extends PostgresIntegrationTest {
    @Autowired private DriverService drivers;
    @Autowired private DriverRepository driverRepository;
    @Autowired private DriverDocumentService documents;
    @Autowired private DriverDocumentRepository documentRepository;
    @Autowired private DriverDocumentContentRepository contentRepository;
    @Autowired private SectorRepository sectors;
    @Autowired private UserRepository users;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;

    @Test
    void uploadsReplacesAndDownloadsDurableVersionsAfterDriverDeactivation() throws Exception {
        Fixture fixture = fixture();
        byte[] first = pdf("primeira versão");
        byte[] replacement = pdf("segunda versão");
        String location = mvc.perform(multipart("/api/v1/drivers/{id}/documents", fixture.driver().getId())
                        .file(new MockMultipartFile("file", "cnh.pdf", "application/pdf", first))
                        .param("type", "CNH").with(user(fixture.actor())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.revision").value(1))
                .andReturn().getResponse().getHeader("Location");
        UUID firstId = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));

        mvc.perform(multipart(HttpMethod.PUT, location)
                        .file(new MockMultipartFile("file", "cnh-atualizada.pdf", "application/pdf", replacement))
                        .with(user(fixture.actor())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.previousDocumentId").value(firstId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        var history = documents.list(fixture.driver().getId());
        assertThat(history).hasSize(2).extracting(document -> document.getStatus())
                .containsExactlyInAnyOrder(RecordStatus.ACTIVE, RecordStatus.REPLACED);
        UUID replacementId = history.stream().filter(document -> document.getStatus() == RecordStatus.ACTIVE)
                .findFirst().orElseThrow().getId();
        assertThat(jdbc.queryForObject("SELECT file_content FROM driver_document_contents WHERE document_id = ?",
                byte[].class, firstId)).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT file_content FROM driver_document_contents WHERE document_id = ?",
                byte[].class, replacementId)).isEqualTo(replacement);

        // A new service instance reads the committed bytes from PostgreSQL, without any in-memory upload cache.
        var freshService = new DriverDocumentService(driverRepository, documentRepository, contentRepository);
        assertThat(freshService.download(fixture.driver().getId(), replacementId).content()).isEqualTo(replacement);
        drivers.deactivate(fixture.driver().getId());
        mvc.perform(get(location + "/content").with(user(fixture.actor())))
                .andExpect(status().isOk()).andExpect(content().bytes(first));
        mvc.perform(get("/api/v1/drivers/{id}/documents/{documentId}/content", fixture.driver().getId(), replacementId)
                        .with(user(fixture.actor())))
                .andExpect(status().isOk()).andExpect(content().bytes(replacement));
        mvc.perform(multipart(HttpMethod.PUT, location)
                        .file(new MockMultipartFile("file", "cnh.pdf", "application/pdf", first))
                        .with(user(fixture.actor())))
                .andExpect(status().isConflict());
    }

    @Test
    void backendBlocksAnonymousUnauthorizedAndCrossDriverDocumentAccess() throws Exception {
        Fixture owner = fixture();
        Fixture other = fixture();
        var document = documents.register(owner.driver().getId(), DriverDocumentType.IDENTIDADE,
                new MockMultipartFile("file", "identidade.pdf", "application/pdf", pdf("identidade")), owner.actor().id());
        String path = "/api/v1/drivers/" + owner.driver().getId() + "/documents/" + document.getId() + "/content";
        AuthenticatedUser employee = new AuthenticatedUser(owner.actor().id(), null, "Funcionário", "employee@example.test", "",
                UserRole.EMPLOYEE, true, Set.of(Permission.USERS_READ));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user(employee))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/drivers/{id}/documents/{documentId}/content", other.driver().getId(), document.getId())
                        .with(user(owner.actor())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/drivers/{id}/documents", owner.driver().getId()).with(user(owner.actor())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].filename").value("identidade.pdf"))
                .andExpect(jsonPath("$[0].content").doesNotExist());
    }

    @Test
    void serializesConcurrentNewVersionsWithoutLosingHistory() throws Exception {
        Fixture fixture = fixture();
        CompletableFuture<?> first = CompletableFuture.runAsync(() -> documents.register(fixture.driver().getId(),
                DriverDocumentType.CNH, new MockMultipartFile("file", "um.pdf", "application/pdf", pdf("um")), fixture.actor().id()));
        CompletableFuture<?> second = CompletableFuture.runAsync(() -> documents.register(fixture.driver().getId(),
                DriverDocumentType.CNH, new MockMultipartFile("file", "dois.pdf", "application/pdf", pdf("dois")), fixture.actor().id()));
        CompletableFuture.allOf(first, second).get(15, TimeUnit.SECONDS);
        var history = documents.list(fixture.driver().getId());
        assertThat(history).hasSize(2).extracting(document -> document.getRevision()).containsExactlyInAnyOrder(1, 2);
        assertThat(history.stream().filter(document -> document.getStatus() == RecordStatus.ACTIVE).count()).isEqualTo(1);
        assertThat(history).allSatisfy(document -> assertThat(contentRepository.existsById(document.getId())).isTrue());
    }

    private Fixture fixture() {
        Sector sector = sectors.saveAndFlush(new Sector("Documentos " + UUID.randomUUID()));
        User account = users.saveAndFlush(new User(sector, "Motorista de documentos", UUID.randomUUID() + "@example.test", "hash", UserRole.MOTORISTA));
        Driver driver = drivers.create(account.getId());
        AuthenticatedUser actor = new AuthenticatedUser(account.getId(), sector.getId(), account.getName(), account.getEmail(), "",
                UserRole.GESTOR_FROTA, true, Set.of(Permission.DRIVERS_READ, Permission.DRIVERS_WRITE));
        return new Fixture(driver, actor);
    }

    private static byte[] pdf(String label) {
        return ("%PDF-1.4\n% " + label + "\n1 0 obj<</Type/Catalog>>endobj\n%%EOF").getBytes(StandardCharsets.UTF_8);
    }

    private record Fixture(Driver driver, AuthenticatedUser actor) {}
}
