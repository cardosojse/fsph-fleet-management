package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.models.Driver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DriverRegistrationService {
    private final DriverService drivers;
    private final UserService users;
    private final DriverLicenseService licenses;
    private final DriverDocumentService documents;
    public DriverRegistrationService(DriverService drivers, UserService users,
                                     DriverLicenseService licenses, DriverDocumentService documents) {
        this.drivers=drivers; this.users=users; this.licenses=licenses; this.documents=documents;
    }
    @Transactional
    public Driver register(RegisterDriverRequest request, MultipartFile cnh, MultipartFile[] attachments) {
        var userId=request.userId();
        if (request.newUser()!=null) {
            var auth=SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || auth.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("USERS_WRITE")))
                throw new AccessDeniedException("Sem permissão para cadastrar usuários");
            var u=request.newUser();
            userId=users.create(u.sectorId(), u.name(), u.email(), u.password(), UserRole.MOTORISTA).getId();
        }
        var driver=drivers.create(userId);
        var l=request.license();
        var license=licenses.register(driver.getId(), l.licenseNumber(), l.category(), l.issuedOn(), l.expiresOn());
        if (cnh!=null) documents.upload(driver.getId(), license.getId(), cnh);
        if (attachments!=null) {
            if (attachments.length>5) throw new br.com.gestaofrota.domain.exceptions.InvalidRequestException("Envie até cinco documentos adicionais");
            for (var file:attachments) documents.upload(driver.getId(), null, file);
        }
        return driver;
    }
}
