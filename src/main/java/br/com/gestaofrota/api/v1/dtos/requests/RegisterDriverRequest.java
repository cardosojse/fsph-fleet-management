package br.com.gestaofrota.api.v1.dtos.requests;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;

public record RegisterDriverRequest(
        UUID userId,
        @Valid NewUser newUser,
        @NotNull @Valid RegisterDriverLicenseRequest license
) {
    @AssertTrue(message = "Informe um usuário existente ou os dados do novo usuário")
    public boolean isUserSelectionValid() { return (userId == null) != (newUser == null); }

    public record NewUser(@NotNull UUID sectorId, @NotBlank @Size(max=150) String name,
                          @NotBlank @Email @Size(max=255) String email,
                          @NotBlank @Size(min=8, max=72) String password) {}
}
