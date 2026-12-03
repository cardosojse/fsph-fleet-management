package br.com.gestaofrota;

import br.com.gestaofrota.api.v1.dtos.requests.*;
import br.com.gestaofrota.application.services.*;
import br.com.gestaofrota.domain.exceptions.*;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.infra.repositories.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import java.time.LocalDate;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class DriverRegistrationIntegrationTests extends PostgresIntegrationTest {
    @Autowired DriverRegistrationService registration;
    @Autowired DriverDocumentService documents;
    @Autowired DriverLicenseService licenses;
    @Autowired SectorRepository sectors;
    @Autowired UserRepository users;
    @Autowired DriverDocumentRepository files;

    private RegisterDriverRequest request(String email) {
        var sector=sectors.save(new Sector("Motoristas " + UUID.randomUUID()));
        return new RegisterDriverRequest(null, new RegisterDriverRequest.NewUser(sector.getId(), "Motorista", email, "Senha12345"),
                new RegisterDriverLicenseRequest(UUID.randomUUID().toString().substring(0,20), "B", LocalDate.now(), LocalDate.now().plusYears(2)));
    }
    @Test @WithMockUser(authorities={"DRIVERS_WRITE", "USERS_WRITE"})
    void registersUserDriverLicenseAndPersistentAttachmentTogether() throws Exception {
        var file=new MockMultipartFile("cnh", "cnh.pdf", "application/pdf", "%PDF-1.7\nCNH".getBytes());
        var driver=registration.register(request(UUID.randomUUID()+"@test.com"), file, null);
        var license=licenses.list(driver.getId()).getFirst();
        var stored=documents.list(driver.getId()).getFirst();
        assertThat(stored.getLicenseId()).isEqualTo(license.getId());
        assertThat(files.findById(stored.getId()).orElseThrow().getContent()).isEqualTo(file.getBytes());
        assertThatThrownBy(() -> documents.find(UUID.randomUUID(), stored.getId())).isInstanceOf(ResourceNotFoundException.class);
    }
    @Test @WithMockUser(authorities={"DRIVERS_WRITE", "USERS_WRITE"})
    void invalidFileRollsBackUserAndDriver() {
        var email=UUID.randomUUID()+"@test.com";
        var file=new MockMultipartFile("cnh", "fake.pdf", "application/pdf", "invalid".getBytes());
        assertThatThrownBy(() -> registration.register(request(email), file, null)).isInstanceOf(InvalidRequestException.class);
        assertThat(users.existsByEmailIgnoreCase(email)).isFalse();
    }
    @Test @WithMockUser(authorities="DRIVERS_WRITE")
    void creatingUserRequiresUserWritePermission() {
        assertThatThrownBy(() -> registration.register(request(UUID.randomUUID()+"@test.com"), null, null))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }
}
