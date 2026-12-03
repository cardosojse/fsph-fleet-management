package br.com.gestaofrota.api.v1.dtos;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DriverRegistrationRequestSecurityTests {
    @Test
    void debugLoggingCannotExposeCredentialsOrPersonalDataFromTheRegistrationRequest() {
        var request = new RegisterDriverRequest("Nome reservado", "privado@example.test", "senha-reservada-2026",
                UUID.randomUUID(), "11144477735", "79999991234", "MAT-RESERVADA", "CNH-RESERVADA", "B",
                LocalDate.of(2030, 12, 31), null);
        assertThat(request.toString()).doesNotContain(request.password(), request.email(), request.name(),
                request.cpf(), request.phone(), request.employeeNumber(), request.licenseNumber());
    }
}
