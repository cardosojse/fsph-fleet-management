package br.com.gestaofrota.api.v1.dtos.requests;

import br.com.gestaofrota.api.v1.validation.VehicleNumberDeserializers;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import java.util.UUID;

public record CreateVehicleRequest(
        UUID sectorId,
        @NotBlank(message = "Informe a placa")
        @Size(max = 11, message = "A placa deve ter até 10 caracteres, além do hífen opcional")
        @Pattern(regexp = "(?i)[a-z0-9]{3}-?[a-z0-9]{4,7}",
                message = "Placa deve conter de 7 a 10 letras ou números, com hífen opcional após o terceiro caractere") String plate,
        @NotBlank(message = "Informe o modelo") @Size(max = 150, message = "O modelo deve ter até 150 caracteres") String model,
        @JsonDeserialize(using = VehicleNumberDeserializers.Capacity.class)
        @NotNull(message = "Informe a capacidade") @Positive(message = "A capacidade deve ser maior que zero") Integer capacity,
        @NotBlank(message = "Informe o tipo de uso") @Size(max = 50, message = "O tipo de uso deve ter até 50 caracteres") String usageType,
        @JsonDeserialize(using = VehicleNumberDeserializers.Odometer.class)
        @NotNull(message = "Informe a quilometragem atual") @PositiveOrZero(message = "A quilometragem atual não pode ser negativa") Long currentOdometerKm,
        @Min(1900) @Max(2100) Integer year,
        @Size(max = 30) String fuelType,
        @Size(max = 50) String category,
        @Size(max = 2000) String notes
) {
    public CreateVehicleRequest {
        plate = plate == null ? null : plate.trim();
        model = model == null ? null : model.trim();
        usageType = usageType == null ? null : usageType.trim();
    }
}
