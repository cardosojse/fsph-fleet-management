
package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateDriverRequest;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverLicense;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.User;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.time.LocalDate;
import java.util.Objects;
import java.nio.charset.StandardCharsets;

@Service
public class DriverService {

    private final DriverRepository drivers;
    private final UserRepository users;
    private final UserService userService;
    private final DriverLicenseService licenses;

    public DriverService(DriverRepository drivers, UserRepository users, UserService userService,
                         DriverLicenseService licenses) {
        this.drivers = drivers;
        this.users = users;
        this.userService = userService;
        this.licenses = licenses;
    }

    @Transactional(readOnly = true)
    public List<Driver> list() {
        return drivers.findAll(Sort.by("id"));
    }

    @Transactional(readOnly = true)
    public List<User> candidates() {
        var registered=drivers.findAll().stream().map(d -> d.getUser().getId()).collect(java.util.stream.Collectors.toSet());
        return users.findAll(Sort.by("name")).stream()
                .filter(u -> u.isActive() && u.getRole()==UserRole.MOTORISTA && !registered.contains(u.getId())).toList();
    }

    @Transactional(readOnly = true)
    public Driver find(UUID id) {
        return drivers.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Motorista", id));
    }

    @Transactional
    public Driver create(UUID userId) {

        User user = users.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Usuário", userId));

        if (!user.isActive() || user.getRole() != UserRole.MOTORISTA) {
            throw new ConflictException(
                    "O usuário deve estar ativo e possuir perfil MOTORISTA"
            );
        }

        if (drivers.existsByUserId(userId)) {
            throw new ConflictException(
                    "Este usuário já possui cadastro de motorista"
            );
        }

        return drivers.save(new Driver(user));
    }

    /** Creates account, profile and initial license in the same database transaction. */
    @Transactional
    public Driver register(RegisterDriverRequest request) {
        if (request.password() != null && request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InvalidRequestException("A senha deve ter até 72 bytes em UTF-8; reduza o tamanho ou a quantidade de caracteres acentuados");
        }
        String cpf = normalizeCpf(request.cpf());
        if (cpf == null) {
            throw new InvalidRequestException("Informe o CPF do motorista");
        }
        String phone = normalizePhone(request.phone());
        String employeeNumber = normalizeEmployeeNumber(request.employeeNumber());
        checkProfileDuplicates(null, cpf, employeeNumber);
        User user = userService.create(request.sectorId(), request.name(), request.email(),
                request.password(), UserRole.MOTORISTA);
        Driver driver = new Driver(user);
        driver.updateProfile(cpf, phone, employeeNumber);
        driver = drivers.saveAndFlush(driver);
        licenses.register(driver.getId(), request.licenseNumber(), request.licenseCategory(),
                request.licenseIssuedAt(), request.licenseExpiresAt());
        return driver;
    }

    @Transactional
    public Driver update(UUID id, UpdateDriverRequest request) {
        Driver driver = drivers.lockById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Motorista", id));
        User user = driver.getUser();
        if (user.getRole() != UserRole.MOTORISTA) {
            throw new ConflictException("O usuário vinculado deve possuir perfil MOTORISTA para editar este cadastro. Regularize o perfil na administração de usuários");
        }
        String cpf = normalizeCpf(request.cpf());
        String phone = normalizePhone(request.phone());
        String employeeNumber = normalizeEmployeeNumber(request.employeeNumber());
        checkProfileDuplicates(id, cpf, employeeNumber);

        userService.update(user.getId(), request.sectorId(), request.name(), request.email(), null,
                user.getRole(), user.isActive());
        driver.updateProfile(cpf, phone, employeeNumber);
        if (request.active() != null) {
            if (request.active()) {
                if (!user.isActive() || user.getRole() != UserRole.MOTORISTA) {
                    throw new ConflictException("O usuário deve estar ativo e possuir perfil MOTORISTA para reativar o motorista");
                }
                driver.reactivate();
            } else {
                driver.deactivate();
            }
        }

        if (request.licenseNumber() != null || request.licenseCategory() != null
                || request.licenseExpiresAt() != null || request.licenseIssuedAt() != null) {
            if (request.licenseNumber() == null || request.licenseNumber().isBlank()
                    || request.licenseCategory() == null || request.licenseCategory().isBlank()
                    || request.licenseExpiresAt() == null) {
                throw new InvalidRequestException("Informe número, categoria e validade da CNH para atualizá-la");
            }
            DriverLicense current = licenses.current(id);
            LocalDate issueDate = issuedOn(request.licenseIssuedAt(), current);
            if (current == null || !current.getLicenseNumber().equalsIgnoreCase(request.licenseNumber().trim())
                    || !current.getCategory().equalsIgnoreCase(request.licenseCategory().trim())
                    || !current.getExpiresOn().equals(request.licenseExpiresAt())
                    || !Objects.equals(current.getIssuedOn(), issueDate)) {
                licenses.register(id, request.licenseNumber(), request.licenseCategory(), issueDate,
                        request.licenseExpiresAt());
            }
        }
        // Initialize response associations while the transaction is still open.
        user.getSector().getName();
        return driver;
    }

    @Transactional
    public void deactivate(UUID id) {
        Driver driver = find(id);
        driver.deactivate();
    }

    @Transactional(readOnly = true)
    public List<Driver> findByActive(boolean active) {
        return drivers.findByActive(active);
    }

    @Transactional(readOnly = true)
    public List<Driver> findByRole(UserRole role) {
        return drivers.findByUser_Role(role);
    }

    @Transactional(readOnly = true)
    public List<Driver> findBySector(Sector sector) {
        return drivers.findByUser_Sector(sector);
    }

    @Transactional(readOnly = true)
    public List<Driver> findBySectorId(UUID sectorId) {
        return drivers.findByUser_SectorId(sectorId);
    }

    private LocalDate issuedOn(LocalDate requested, DriverLicense current) {
        if (requested != null) return requested;
        if (current != null) return current.getIssuedOn();
        return null;
    }

    private void checkProfileDuplicates(UUID id, String cpf, String employeeNumber) {
        if (cpf != null && (id == null ? drivers.existsByCpf(cpf) : drivers.existsByCpfAndIdNot(cpf, id))) {
            throw new ConflictException("Já existe um motorista com este CPF");
        }
        if (employeeNumber != null && (id == null ? drivers.existsByEmployeeNumberIgnoreCase(employeeNumber)
                : drivers.existsByEmployeeNumberIgnoreCaseAndIdNot(employeeNumber, id))) {
            throw new ConflictException("Já existe um motorista com esta matrícula");
        }
    }

    private String normalizeCpf(String value) {
        if (value == null || value.isBlank()) return null;
        if (!value.matches("[0-9.\\s-]+")) throw new InvalidRequestException("CPF inválido");
        String cpf = value.replaceAll("\\D", "");
        if (cpf.length() != 11 || cpf.chars().distinct().count() == 1) {
            throw new InvalidRequestException("CPF inválido: informe os 11 dígitos e verifique os dígitos verificadores");
        }
        for (int length = 9; length <= 10; length++) {
            int sum = 0;
            for (int index = 0; index < length; index++) {
                sum += Character.digit(cpf.charAt(index), 10) * (length + 1 - index);
            }
            int digit = (sum * 10) % 11;
            if (digit == 10) digit = 0;
            if (digit != Character.digit(cpf.charAt(length), 10)) throw new InvalidRequestException("CPF inválido");
        }
        return cpf;
    }

    private String normalizePhone(String value) {
        if (value == null || value.isBlank()) return null;
        if (!value.matches("[+()0-9.\\s-]+")) throw new InvalidRequestException("Telefone inválido");
        String phone = value.replaceAll("\\D", "");
        if (phone.length() < 10 || phone.length() > 13) {
            throw new InvalidRequestException("Telefone inválido: informe DDD e número, com 10 a 13 dígitos");
        }
        return phone;
    }

    private String normalizeEmployeeNumber(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > 50) throw new InvalidRequestException("A matrícula deve ter até 50 caracteres");
        return normalized;
    }

}
