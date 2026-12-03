package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.RegisterDriverRequest;
import br.com.gestaofrota.api.v1.dtos.responses.DriverResponse;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

/** One transaction owns the account, operational record, license and private attachments. */
@Service
public class DriverRegistrationService {
    private final DriverService drivers;
    private final DriverLicenseService licenses;
    private final DriverDocumentService documents;

    public DriverRegistrationService(DriverService drivers, DriverLicenseService licenses,
                                     DriverDocumentService documents) {
        this.drivers = drivers;
        this.licenses = licenses;
        this.documents = documents;
    }

    @Transactional
    public DriverResponse register(RegisterDriverRequest profile, List<DriverDocumentType> types,
                                   List<MultipartFile> files, UUID actorId) {
        var prepared = documents.prepare(types == null ? List.of() : types,
                files == null ? List.of() : files);
        var driver = drivers.register(profile);
        documents.storePrepared(driver.getId(), prepared, actorId);
        return DriverResponse.from(driver, licenses.current(driver.getId()));
    }
}
