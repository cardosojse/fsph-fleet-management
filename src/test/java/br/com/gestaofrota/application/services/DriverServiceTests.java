package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateDriverRequest;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverLicense;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.User;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DriverServiceTests {
    @Mock private DriverRepository drivers;
    @Mock private UserRepository users;
    @Mock private UserService userService;
    @Mock private DriverLicenseService licenses;
    @InjectMocks private DriverService service;

    @Test
    void registrationNormalizesProfileAndCreatesMotoristAccountAndLicense() {
        RegisterDriverRequest request = registration("529.982.247-25");
        User user = user();
        when(userService.create(request.sectorId(), request.name(), request.email(), request.password(),
                UserRole.MOTORISTA)).thenReturn(user);
        UUID driverId = UUID.randomUUID();
        when(drivers.saveAndFlush(any(Driver.class))).thenAnswer(invocation -> {
            Driver driver = invocation.getArgument(0);
            ReflectionTestUtils.setField(driver, "id", driverId);
            return driver;
        });

        Driver result = service.register(request);

        assertThat(result.getCpf()).isEqualTo("52998224725");
        assertThat(result.getPhone()).isEqualTo("79999991234");
        assertThat(result.getEmployeeNumber()).isEqualTo("MAT-01");
        assertThat(result.getUser()).isSameAs(user);
        verify(licenses).register(eq(driverId), eq("CNH-123"), eq("B"), isNull(),
                eq(request.licenseExpiresAt()));
    }

    @Test
    void invalidCpfDoesNotCreateAnAccount() {
        assertThatThrownBy(() -> service.register(registration("111.111.111-11")))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("CPF");
        verifyNoInteractions(userService, licenses);
        verify(drivers, never()).saveAndFlush(any());
    }

    @Test
    void rejectsMultibytePasswordExceedingBcryptLimitBeforeCreatingAccount() {
        RegisterDriverRequest original = registration("529.982.247-25");
        RegisterDriverRequest request = new RegisterDriverRequest(original.name(), original.email(), "á".repeat(40),
                original.sectorId(), original.cpf(), original.phone(), original.employeeNumber(),
                original.licenseNumber(), original.licenseCategory(), original.licenseExpiresAt(), null);

        assertThatThrownBy(() -> service.register(request)).isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("72 bytes");
        verifyNoInteractions(drivers, userService, licenses);
    }

    @Test
    void duplicateCpfDoesNotCreateAnAccount() {
        when(drivers.existsByCpf("52998224725")).thenReturn(true);
        assertThatThrownBy(() -> service.register(registration("529.982.247-25")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("CPF");
        verifyNoInteractions(userService, licenses);
    }

    @Test
    void duplicateEmployeeNumberDoesNotCreateAnAccount() {
        when(drivers.existsByEmployeeNumberIgnoreCase("MAT-01")).thenReturn(true);
        assertThatThrownBy(() -> service.register(registration("529.982.247-25")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("matrícula");
        verifyNoInteractions(userService, licenses);
    }

    @Test
    void unchangedLicenseDoesNotProduceAnotherHistoryVersion() {
        Driver driver = driver();
        UUID id = driver.getId();
        LocalDate issuedOn = LocalDate.now().minusYears(1);
        LocalDate expiresOn = LocalDate.now().plusYears(1);
        when(drivers.lockById(id)).thenReturn(Optional.of(driver));
        when(licenses.current(id)).thenReturn(new DriverLicense(driver, "CNH-123", "B", issuedOn, expiresOn));

        service.update(id, new UpdateDriverRequest("Novo Nome", "novo@exemplo.com", UUID.randomUUID(),
                "52998224725", null, null, null, "cnh-123", "b", expiresOn, null));

        verify(licenses, never()).register(any(), any(), any(), any(), any());
        verify(userService).update(eq(driver.getUser().getId()), any(), eq("Novo Nome"), eq("novo@exemplo.com"),
                isNull(), eq(UserRole.MOTORISTA), eq(true));
    }

    @Test
    void cannotReactivateDriverOfInactiveUser() {
        Driver driver = driver();
        driver.deactivate();
        driver.getUser().deactivate();
        when(drivers.lockById(driver.getId())).thenReturn(Optional.of(driver));

        assertThatThrownBy(() -> service.update(driver.getId(), new UpdateDriverRequest("Nome", "a@example.com",
                UUID.randomUUID(), null, null, null, true, null, null, null, null)))
                .isInstanceOf(ConflictException.class);
        assertThat(driver.isActive()).isFalse();
    }

    @Test
    void cannotEditLinkedAccountAfterItsRoleWasChangedFromMotorist() {
        Driver driver = driver();
        User user = driver.getUser();
        user.update(user.getSector(), user.getName(), user.getEmail(), UserRole.ADMIN, true);
        when(drivers.lockById(driver.getId())).thenReturn(Optional.of(driver));

        assertThatThrownBy(() -> service.update(driver.getId(), new UpdateDriverRequest("Alteração indevida",
                "outro@example.com", UUID.randomUUID(), null, null, null, null, null, null, null, null)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Regularize o perfil");

        verifyNoInteractions(userService, licenses);
        assertThat(user.getName()).isEqualTo("Nome");
        assertThat(user.getEmail()).isEqualTo("a@example.com");
        assertThat(user.getRole()).isEqualTo(UserRole.ADMIN);
    }

    private RegisterDriverRequest registration(String cpf) {
        return new RegisterDriverRequest("Motorista", "motorista@example.com", "senha-segura", UUID.randomUUID(),
                cpf, "(79) 99999-1234", " MAT-01 ", "CNH-123", "B", LocalDate.now().plusYears(1), null);
    }

    private Driver driver() {
        Driver driver = new Driver(user());
        ReflectionTestUtils.setField(driver, "id", UUID.randomUUID());
        return driver;
    }

    private User user() {
        User user = new User(new Sector("Frota"), "Nome", "a@example.com", "hash", UserRole.MOTORISTA);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }
}
