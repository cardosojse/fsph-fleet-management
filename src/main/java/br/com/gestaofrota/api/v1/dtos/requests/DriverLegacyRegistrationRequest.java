package br.com.gestaofrota.api.v1.dtos.requests;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Compatibility input for the original multipart data part; profile remains the institutional contract. */
public record DriverLegacyRegistrationRequest(
        UUID userId,
        @Valid NewUser newUser,
        @NotNull @Valid RegisterDriverLicenseRequest license
) {
    @AssertTrue(message = "Informe um usuário existente ou os dados do novo usuário")
    public boolean isUserSelectionValid() {
        return (userId == null) != (newUser == null);
    }

    @Override
    public String toString() { return "DriverLegacyRegistrationRequest[conteúdo protegido]"; }

    public record NewUser(
            @NotNull UUID sectorId,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 72) String password
    ) {
        @Override
        public String toString() { return "NewUser[conteúdo protegido]"; }
    }
}
