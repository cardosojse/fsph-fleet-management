package br.com.gestaofrota;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateDriverRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.application.services.DriverLicenseService;
import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.domain.enums.RecordStatus;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class DriverProfileIntegrationTests extends PostgresIntegrationTest {
    @Autowired private DriverService drivers;
    @Autowired private DriverLicenseService licenses;
    @Autowired private DriverRepository driverRepository;
    @Autowired private UserRepository users;
    @Autowired private SectorRepository sectors;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void registrationPersistsProfileAccountAndLicenseThenCanEditAndSoftDeactivate() {
        RegisterDriverRequest request = request(cpf(), licenseNumber());
        Driver created = drivers.register(request);
        Driver reloaded = drivers.find(created.getId());
        DriverResponse response = DriverResponse.from(reloaded, licenses.current(created.getId()));
        assertThat(response.cpf()).isEqualTo(request.cpf());
        assertThat(response.phone()).isEqualTo("79999991234");
        assertThat(response.employeeNumber()).isEqualTo(request.employeeNumber());
        assertThat(response.currentLicense().licenseNumber()).isEqualToIgnoringCase(request.licenseNumber());
        assertThat(response.currentLicense().issuedOn()).isNull();
        assertThat(response.sectorName()).isNotBlank();
        assertThat(reloaded.getUser().getRole()).isEqualTo(UserRole.MOTORISTA);
        assertThat(passwordEncoder.matches(request.password(), reloaded.getUser().getPassword())).isTrue();

        Sector newSector = sectors.save(new Sector("Setor " + UUID.randomUUID()));
        drivers.update(created.getId(), new UpdateDriverRequest("Nome Editado", email(), newSector.getId(),
                request.cpf(), "(79) 3333-1234", request.employeeNumber(), true,
                request.licenseNumber(), "D", request.licenseExpiresAt().plusYears(1), null));
        Driver updated = drivers.find(created.getId());
        assertThat(updated.getUser().getName()).isEqualTo("Nome Editado");
        assertThat(updated.getUser().getSector().getName()).isEqualTo(newSector.getName());
        assertThat(updated.getPhone()).isEqualTo("7933331234");
        assertThat(licenses.list(created.getId())).hasSize(2)
                .extracting(license -> license.getStatus())
                .containsExactlyInAnyOrder(RecordStatus.ACTIVE, RecordStatus.REPLACED);

        drivers.deactivate(created.getId());
        assertThat(drivers.find(created.getId()).isActive()).isFalse();
        assertThat(driverRepository.existsById(created.getId())).isTrue();
        assertThat(licenses.list(created.getId())).hasSize(2);
    }

    @Test
    void duplicateCurrentLicenseRollsBackAccountAndProfile() {
        RegisterDriverRequest first = request(cpf(), licenseNumber());
        drivers.register(first);
        RegisterDriverRequest duplicate = request(cpf(), first.licenseNumber());
        long countBefore = driverRepository.count();
        assertThatThrownBy(() -> drivers.register(duplicate)).isInstanceOf(ConflictException.class);
        assertThat(users.existsByEmailIgnoreCase(duplicate.email())).isFalse();
        assertThat(driverRepository.count()).isEqualTo(countBefore);
        assertThat(driverRepository.existsByCpf(duplicate.cpf())).isFalse();
    }

    @Test
    void profileCannotReuseInactiveDriversCpfOrEmployeeNumber() {
        RegisterDriverRequest first = request(cpf(), licenseNumber());
        Driver driver = drivers.register(first);
        drivers.deactivate(driver.getId());
        assertThatThrownBy(() -> drivers.register(request(first.cpf(), licenseNumber())))
                .isInstanceOf(ConflictException.class).hasMessageContaining("CPF");
        RegisterDriverRequest other = request(cpf(), licenseNumber());
        RegisterDriverRequest duplicate = new RegisterDriverRequest(other.name(), other.email(), other.password(),
                other.sectorId(), other.cpf(), other.phone(), first.employeeNumber().toLowerCase(),
                other.licenseNumber(), other.licenseCategory(), other.licenseExpiresAt(), null);
        assertThatThrownBy(() -> drivers.register(duplicate))
                .isInstanceOf(ConflictException.class).hasMessageContaining("matrícula");
    }

    @Test
    void invalidLicenseCategoryRollsBackWholeRegistration() {
        RegisterDriverRequest other = request(cpf(), licenseNumber());
        RegisterDriverRequest invalid = new RegisterDriverRequest(other.name(), other.email(), other.password(),
                other.sectorId(), other.cpf(), other.phone(), other.employeeNumber(), other.licenseNumber(),
                "XYZ", other.licenseExpiresAt(), null);
        assertThatThrownBy(() -> drivers.register(invalid)).isInstanceOf(InvalidRequestException.class);
        assertThat(users.existsByEmailIgnoreCase(invalid.email())).isFalse();
        assertThat(driverRepository.existsByCpf(invalid.cpf())).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version = '32'",
                Integer.class)).isEqualTo(1);
    }

    private RegisterDriverRequest request(String cpf, String number) {
        Sector sector = sectors.save(new Sector("Setor " + UUID.randomUUID()));
        return new RegisterDriverRequest("Motorista Novo", email(), "senha-segura", sector.getId(), cpf,
                "(79) 99999-1234", "MAT-" + UUID.randomUUID(), number, "B", LocalDate.now().plusYears(2), null);
    }

    private String email() { return "driver-" + UUID.randomUUID() + "@example.com"; }
    private String licenseNumber() { return "CNH-" + UUID.randomUUID().toString().substring(0, 20); }

    private String cpf() {
        StringBuilder digits = new StringBuilder("12");
        for (int i = 2; i < 9; i++) digits.append(ThreadLocalRandom.current().nextInt(10));
        for (int length = 9; length <= 10; length++) {
            int sum = 0;
            for (int i = 0; i < length; i++) sum += (digits.charAt(i) - '0') * (length + 1 - i);
            int digit = (sum * 10) % 11;
            digits.append(digit == 10 ? 0 : digit);
        }
        return digits.toString();
    }
}
