package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.DriverLegacyRegistrationRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

/** One transaction owns the account, operational record, license and private attachments. */
@Service
public class DriverRegistrationService {
    private final DriverService drivers;
    private final DriverLicenseService licenses;
    private final DriverDocumentService documents;
    private final UserService users;

    public DriverRegistrationService(DriverService drivers, DriverLicenseService licenses,
                                     DriverDocumentService documents, UserService users) {
        this.drivers = drivers;
        this.licenses = licenses;
        this.documents = documents;
        this.users = users;
    }

    @Transactional
    @PreAuthorize("hasAuthority('USERS_WRITE')")
    public DriverResponse register(RegisterDriverRequest profile, List<DriverDocumentType> types,
                                   List<MultipartFile> files, UUID actorId) {
        var prepared = documents.prepare(types == null ? List.of() : types,
                files == null ? List.of() : files);
        var driver = drivers.register(profile);
        documents.storePrepared(driver.getId(), prepared, actorId);
        return DriverResponse.from(driver, licenses.current(driver.getId()));
    }

    /** Keeps existing-account registration without granting permission to create or edit users. */
    @Transactional
    public DriverResponse registerLegacy(DriverLegacyRegistrationRequest request, MultipartFile cnh,
                                        List<DriverDocumentType> types, List<MultipartFile> files, UUID actorId) {
        if (request.newUser() != null) {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || authentication.getAuthorities().stream()
                    .noneMatch(authority -> authority.getAuthority().equals("USERS_WRITE"))) {
                throw new AccessDeniedException("Sem permissão para cadastrar usuários");
            }
            if (request.newUser().password().getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new InvalidRequestException("A senha deve ter até 72 bytes em UTF-8");
            }
        }
        List<DriverDocumentType> documentTypes = new ArrayList<>(types == null ? List.of() : types);
        List<MultipartFile> attachments = new ArrayList<>(files == null ? List.of() : files);
        if (cnh != null) {
            documentTypes.addFirst(DriverDocumentType.CNH);
            attachments.addFirst(cnh);
        }
        // Untyped legacy attachments cannot be safely assigned to an institutional document category.
        var prepared = documents.prepare(documentTypes, attachments);
        UUID userId = request.userId();
        if (request.newUser() != null) {
            var account = request.newUser();
            userId = users.create(account.sectorId(), account.name(), account.email(), account.password(),
                    UserRole.MOTORISTA).getId();
        }
        var driver = drivers.create(userId);
        var license = request.license();
        licenses.register(driver.getId(), license.licenseNumber(), license.category(), license.issuedOn(), license.expiresOn());
        documents.storePrepared(driver.getId(), prepared, actorId);
        return DriverResponse.from(driver, licenses.current(driver.getId()));
    }
}
