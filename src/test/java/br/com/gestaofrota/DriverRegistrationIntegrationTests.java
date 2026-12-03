package br.com.gestaofrota;

import br.com.gestaofrota.domain.enums.Permission;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.User;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class DriverRegistrationIntegrationTests extends PostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired SectorRepository sectors;
    @Autowired UserRepository users;

    @Test
    void multipartRegistrationPersistsAccountProfileLicenseAndPrivateContentAtomically() throws Exception {
        User actor = actor();
        String email = email();
        String response = mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(profile(email, actor.getSector().getId()))
                        .file(pdf("cnh.pdf"))
                        .param("documentTypes", "CNH")
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Motorista Integrado"))
                .andExpect(jsonPath("$.currentLicense.category").value("D"))
                .andExpect(jsonPath("$.currentLicense.issuedOn").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        UUID driverId = UUID.fromString(mapper.readTree(response).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email)).isEqualTo(1);
        UUID documentId = jdbc.queryForObject("SELECT id FROM driver_documents WHERE driver_id = ?", UUID.class, driverId);
        byte[] bytes = jdbc.queryForObject("SELECT file_content FROM driver_document_contents WHERE document_id = ?", byte[].class, documentId);
        assertThat(bytes).isEqualTo(pdf("cnh.pdf").getBytes());
        mvc.perform(get("/api/v1/drivers/{id}/documents", driverId).with(user(principal(actor.getId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].filename").value("cnh.pdf"))
                .andExpect(jsonPath("$[0].content").doesNotExist());
        mvc.perform(get("/api/v1/drivers/{id}/documents/{document}/content", driverId, documentId)
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void invalidAttachmentCreatesNoAccountOrDriver() throws Exception {
        User actor = actor();
        String email = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(profile(email, actor.getSector().getId()))
                        .file(new MockMultipartFile("documents", "cnh.pdf", "application/pdf", "executable".getBytes(StandardCharsets.UTF_8)))
                        .param("documentTypes", "CNH")
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }

    @Test
    void lateDocumentPersistenceFailureRollsBackTheAccountAndProfile() throws Exception {
        User actor = actor();
        String email = email();
        byte[] fixture = ("%PDF-1.4\n% late document fixture " + UUID.randomUUID()
                + "\n1 0 obj\n<<>>\nendobj\n%%EOF").getBytes(StandardCharsets.US_ASCII);
        String constraint = "test_driver_content_" + UUID.randomUUID().toString().replace("-", "");
        Map<String, Long> countsBefore = new LinkedHashMap<>();
        for (String table : List.of("users", "drivers", "driver_licenses", "driver_documents",
                "driver_document_contents", "audit_logs")) {
            countsBefore.put(table, jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class));
        }
        // Only the exact unique fixture is rejected, after account/license/metadata writes.
        // PostgresIntegrationTest restricts this DDL to an isolated local database/container.
        jdbc.execute("ALTER TABLE driver_document_contents ADD CONSTRAINT " + constraint
                + " CHECK (file_content <> decode('" + HexFormat.of().formatHex(fixture) + "', 'hex')) NOT VALID");
        try {
            var result = mvc.perform(multipart("/api/v1/drivers/registration")
                            .file(profile(email, actor.getSector().getId()))
                            .file(new MockMultipartFile("documents", "cnh.pdf", "application/pdf", fixture))
                            .param("documentTypes", "CNH")
                            .with(user(principal(actor.getId()))))
                    .andExpect(status().isConflict()).andReturn();
            assertThat(result.getResolvedException()).hasStackTraceContaining(constraint);
            assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
            countsBefore.forEach((table, count) -> assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM " + table, Long.class)).as(table + " has no orphan rows").isEqualTo(count));
        } finally {
            jdbc.execute("ALTER TABLE driver_document_contents DROP CONSTRAINT " + constraint);
        }
    }

    @Test
    void registrationRequiresAuthenticationAndWritePermission() throws Exception {
        User actor = actor();
        mvc.perform(multipart("/api/v1/drivers/registration").file(profile(email(), actor.getSector().getId())))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/v1/drivers/registration").file(profile(email(), actor.getSector().getId()))
                        .with(user("reader").authorities(() -> "DRIVERS_READ")))
                .andExpect(status().isForbidden());
    }

    @Test
    void driverWriterWithoutUserWritePermissionCannotCreateAccount() throws Exception {
        User actor = actor();
        String email = email();
        AuthenticatedUser driverWriter = new AuthenticatedUser(actor.getId(), actor.getSector().getId(),
                actor.getName(), actor.getEmail(), "", UserRole.GESTOR_FROTA, true,
                Set.of(Permission.DRIVERS_READ, Permission.DRIVERS_WRITE));
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(profile(email, actor.getSector().getId()))
                        .with(user(driverWriter)))
                .andExpect(status().isForbidden());
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }

    @Test
    void legacyExistingUserRegistrationNeedsOnlyDriverWriteAndStoresCnhPrivately() throws Exception {
        User actor = actor();
        User candidate = candidate(actor.getSector());
        int accountsBefore = jdbc.queryForObject("SELECT count(*) FROM users", Integer.class);
        String response = mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(Map.of("userId", candidate.getId(), "license", legacyLicense())))
                        .file(new MockMultipartFile("cnh", "cnh.pdf", "application/pdf", pdf("cnh.pdf").getBytes()))
                        .with(user(driverWriter(actor))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(candidate.getId().toString()))
                .andExpect(jsonPath("$.currentLicense.category").value("B"))
                .andReturn().getResponse().getContentAsString();
        UUID driverId = UUID.fromString(mapper.readTree(response).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(accountsBefore);
        UUID documentId = jdbc.queryForObject("SELECT id FROM driver_documents WHERE driver_id = ? AND type = 'CNH'",
                UUID.class, driverId);
        mvc.perform(get("/api/v1/drivers/{driver}/documents/{document}", driverId, documentId)
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.content").doesNotExist());
        mvc.perform(get("/api/v1/drivers/{driver}/documents/{document}/content", driverId, documentId)
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isOk()).andExpect(content().bytes(pdf("cnh.pdf").getBytes()));
    }

    @Test
    void legacyNewUserRegistrationKeepsAccountAndLicenseFlow() throws Exception {
        User actor = actor();
        String email = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(legacyNewUser(email, actor.getSector().getId())))
                        .file(pdf("residencia.pdf"))
                        .param("documentTypes", "COMPROVANTE_RESIDENCIA")
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.currentLicense.category").value("B"));
        assertThat(users.findByEmailIgnoreCase(email).orElseThrow().getRole()).isEqualTo(UserRole.MOTORISTA);
    }

    @Test
    void legacyNewUserWithoutUserWriteIsForbiddenAndCreatesNoAccount() throws Exception {
        User actor = actor();
        String email = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(legacyNewUser(email, actor.getSector().getId())))
                        .with(user(driverWriter(actor))))
                .andExpect(status().isForbidden());
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }

    @Test
    void legacyInvalidAndUntypedAttachmentsCannotCreateAccountsOrDrivers() throws Exception {
        User actor = actor();
        String invalidEmail = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(legacyNewUser(invalidEmail, actor.getSector().getId())))
                        .file(new MockMultipartFile("cnh", "cnh.pdf", "application/pdf", "invalid".getBytes(StandardCharsets.UTF_8)))
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(invalidEmail)).isFalse();

        String untypedEmail = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(legacyNewUser(untypedEmail, actor.getSector().getId())))
                        .file(pdf("sem-tipo.pdf"))
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(untypedEmail)).isFalse();
    }

    @Test
    void registrationRejectsAmbiguousContractsAndDuplicateCnhBeforeCreatingAccount() throws Exception {
        User actor = actor();
        String email = email();
        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(profile(email, actor.getSector().getId()))
                        .file(legacyData(legacyNewUser(email, actor.getSector().getId())))
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();

        mvc.perform(multipart("/api/v1/drivers/registration")
                        .file(legacyData(legacyNewUser(email, actor.getSector().getId())))
                        .file(new MockMultipartFile("cnh", "cnh.pdf", "application/pdf", pdf("cnh.pdf").getBytes()))
                        .file(pdf("outra-cnh.pdf")).param("documentTypes", "CNH")
                        .with(user(principal(actor.getId()))))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }

    @Test
    void candidatesNeedDriverWriteWithoutUserReadAndExposeOnlySelectionData() throws Exception {
        User actor = actor();
        User candidate = candidate(actor.getSector());
        String response = mvc.perform(get("/api/v1/drivers/candidates").with(user(driverWriter(actor))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var entry = java.util.stream.StreamSupport.stream(mapper.readTree(response).spliterator(), false)
                .filter(node -> node.get("id").asText().equals(candidate.getId().toString())).findFirst().orElseThrow();
        assertThat(entry.get("name").asText()).isEqualTo(candidate.getName());
        assertThat(entry.has("email")).isFalse();
        assertThat(entry.has("password")).isFalse();
        mvc.perform(get("/api/v1/drivers/candidates")
                        .with(user("reader").authorities(() -> "USERS_READ")))
                .andExpect(status().isForbidden());
    }

    private MockMultipartFile legacyData(Map<String, ?> data) {
        return new MockMultipartFile("data", "data.json", "application/json", mapper.writeValueAsBytes(data));
    }

    private Map<String, Object> legacyLicense() {
        return Map.of("licenseNumber", "CNH-" + UUID.randomUUID().toString().substring(0, 8), "category", "B",
                "issuedOn", LocalDate.now().minusYears(1).toString(), "expiresOn", LocalDate.now().plusYears(2).toString());
    }

    private Map<String, Object> legacyNewUser(String email, UUID sectorId) {
        return Map.of("newUser", Map.of("sectorId", sectorId, "name", "Motorista legado", "email", email,
                "password", "Cadastro-Teste-2026!"), "license", legacyLicense());
    }

    private User candidate(Sector sector) {
        return users.save(new User(sector, "Candidato " + UUID.randomUUID(), email(), "hash", UserRole.MOTORISTA));
    }

    private AuthenticatedUser driverWriter(User actor) {
        return new AuthenticatedUser(actor.getId(), actor.getSector().getId(), actor.getName(), actor.getEmail(), "",
                UserRole.GESTOR_FROTA, true, Set.of(Permission.DRIVERS_READ, Permission.DRIVERS_WRITE));
    }

    private MockMultipartFile profile(String email, UUID sectorId) {
        return new MockMultipartFile("profile", "profile.json", "application/json", mapper.writeValueAsBytes(Map.of(
                "name", "Motorista Integrado", "email", email, "password", "Cadastro-Teste-2026!",
                "sectorId", sectorId, "cpf", cpf(), "licenseNumber", "CNH-" + UUID.randomUUID().toString().substring(0, 8),
                "licenseCategory", "D", "licenseExpiresAt", LocalDate.now().plusYears(2).toString())));
    }

    private MockMultipartFile pdf(String filename) {
        return new MockMultipartFile("documents", filename, "application/pdf", "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII));
    }

    private User actor() {
        Sector sector = sectors.save(new Sector("Cadastro " + UUID.randomUUID()));
        return users.save(new User(sector, "Gestor de cadastro", email(), "hash", UserRole.GESTOR_FROTA));
    }

    private AuthenticatedUser principal(UUID id) {
        return new AuthenticatedUser(id, null, "Gestor", "gestor@teste.invalid", "", UserRole.GESTOR_FROTA,
                true, Set.of(Permission.DRIVERS_READ, Permission.DRIVERS_WRITE, Permission.USERS_WRITE));
    }

    private String email() { return "cadastro-" + UUID.randomUUID() + "@example.test"; }

    private String cpf() {
        String value = String.format("%09d", ThreadLocalRandom.current().nextInt(100_000_000, 999_999_999));
        for (int length = 9; length <= 10; length++) {
            int sum = 0;
            for (int i = 0; i < length; i++) sum += (value.charAt(i) - '0') * (length + 1 - i);
            int digit = (sum * 10) % 11;
            value += digit == 10 ? 0 : digit;
        }
        return value;
    }
}
