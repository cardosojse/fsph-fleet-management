package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.requests.DriverLegacyRegistrationRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.application.services.DriverRegistrationService;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.exceptions.UnauthorizedAccessException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1/drivers")
public class DriverRegistrationController {
    private final DriverRegistrationService registration;

    public DriverRegistrationController(DriverRegistrationService registration) {
        this.registration = registration;
    }

    @PostMapping(path = "/registration", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('DRIVERS_WRITE')")
    public ResponseEntity<DriverResponse> register(
            @Valid @RequestPart(value = "profile", required = false) RegisterDriverRequest profile,
            @Valid @RequestPart(value = "data", required = false) DriverLegacyRegistrationRequest data,
            @RequestPart(value = "cnh", required = false) MultipartFile cnh,
            @RequestParam(value = "documentTypes", required = false) List<DriverDocumentType> types,
            @RequestPart(value = "documents", required = false) List<MultipartFile> files,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        if (actor == null) {
            throw new UnauthorizedAccessException();
        }
        if ((profile == null) == (data == null)) {
            throw new InvalidRequestException("Informe os dados do motorista em apenas uma parte: profile ou data");
        }
        if (profile != null && cnh != null) {
            throw new InvalidRequestException("No cadastro por profile, anexe a CNH em documents com documentTypes=CNH");
        }
        var result = profile != null ? registration.register(profile, types, files, actor.id())
                : registration.registerLegacy(data, cnh, types, files, actor.id());
        return ResponseEntity.created(URI.create("/api/v1/drivers/" + result.id())).body(result);
    }
}
