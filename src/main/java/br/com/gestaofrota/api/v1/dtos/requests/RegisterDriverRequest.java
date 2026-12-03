package br.com.gestaofrota.api.v1.dtos.requests;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

public record RegisterDriverRequest(
        @NotBlank(message = "Informe o nome") @Size(max = 150, message = "O nome deve ter até 150 caracteres") String name,
        @NotBlank(message = "Informe o e-mail") @Email(message = "Informe um e-mail válido")
        @Size(max = 255, message = "O e-mail deve ter até 255 caracteres") String email,
        @NotBlank(message = "Informe a senha") @Size(min = 8, max = 72, message = "A senha deve ter entre 8 e 72 caracteres") String password,
        @NotNull(message = "Selecione o setor") UUID sectorId,
        @NotBlank(message = "Informe o CPF") @Size(max = 14, message = "O CPF deve conter 11 dígitos") String cpf,
        @Size(max = 20, message = "O telefone deve ter até 20 caracteres") String phone,
        @Size(max = 50, message = "A matrícula deve ter até 50 caracteres") String employeeNumber,
        @NotBlank(message = "Informe o número da CNH") @Size(max = 30, message = "O número da CNH deve ter até 30 caracteres") String licenseNumber,
        @NotBlank(message = "Informe a categoria da CNH") @Size(max = 10, message = "Categoria de CNH inválida") String licenseCategory,
        @NotNull(message = "Informe a validade da CNH") LocalDate licenseExpiresAt,
        LocalDate licenseIssuedAt
) {
    @Override
    public String toString() {
        return "RegisterDriverRequest[conteúdo protegido]";
    }
}
