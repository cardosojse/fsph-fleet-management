package br.com.gestaofrota.api.v1.dtos.responses;

import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverLicense;
import java.time.Instant;
import java.util.UUID;

public record DriverResponse(
        UUID id,
        UUID userId,
        String name,
        String email,
        UUID sectorId,
        boolean active,
        boolean userActive,
        Instant createdAt,
        String cpf,
        String phone,
        String employeeNumber,
        String sectorName,
        DriverLicenseResponse currentLicense
) {
    public static DriverResponse from(Driver driver) {
        return from(driver, null);
    }

    public static DriverResponse from(Driver driver, DriverLicense currentLicense) {
        return new DriverResponse(
                driver.getId(),
                driver.getUser().getId(),
                driver.getUser().getName(),
                driver.getUser().getEmail(),
                driver.getUser().getSector().getId(),
                driver.isActive(),
                driver.getUser().isActive(),
                driver.getCreatedAt(),
                driver.getCpf(),
                driver.getPhone(),
                driver.getEmployeeNumber(),
                driver.getUser().getSector().getName(),
                currentLicense == null ? null : DriverLicenseResponse.from(currentLicense)
        );
    }
}
