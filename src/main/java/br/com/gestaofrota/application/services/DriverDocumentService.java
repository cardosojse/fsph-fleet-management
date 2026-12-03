package br.com.gestaofrota.application.services;

import br.com.gestaofrota.domain.exceptions.*;
import br.com.gestaofrota.domain.models.DriverDocument;
import br.com.gestaofrota.infra.repositories.DriverDocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class DriverDocumentService {
    private final DriverService drivers;
    private final DriverLicenseService licenses;
    private final DriverDocumentRepository documents;
    public DriverDocumentService(DriverService drivers, DriverLicenseService licenses, DriverDocumentRepository documents) {
        this.drivers=drivers; this.licenses=licenses; this.documents=documents;
    }
    @Transactional(readOnly=true)
    public List<DriverDocument> list(UUID driverId) { drivers.find(driverId); return documents.findByDriverIdOrderByCreatedAtDesc(driverId); }
    @Transactional(readOnly=true)
    public DriverDocument find(UUID driverId, UUID documentId) {
        return documents.findByIdAndDriverId(documentId, driverId)
                .orElseThrow(() -> new ResourceNotFoundException("Documento do motorista", documentId));
    }
    @Transactional
    public DriverDocument upload(UUID driverId, UUID licenseId, MultipartFile file) {
        if (!drivers.find(driverId).isActive()) throw new ConflictException("Motorista inativo");
        if (licenseId!=null) licenses.find(driverId, licenseId);
        if (file.isEmpty() || file.getSize()>5*1024*1024) throw new InvalidRequestException("Arquivo deve ter até 5 MB e não pode ser vazio");
        try {
            byte[] bytes=file.getBytes();
            String type;
            if (starts(bytes, "%PDF-".getBytes(StandardCharsets.US_ASCII))) type="application/pdf";
            else if (starts(bytes, new byte[]{(byte)0xff,(byte)0xd8,(byte)0xff})) type="image/jpeg";
            else if (starts(bytes, new byte[]{(byte)137,80,78,71,13,10,26,10})) type="image/png";
            else throw new InvalidRequestException("Envie um PDF ou uma imagem PNG/JPEG válida");
            String name=Optional.ofNullable(file.getOriginalFilename()).orElse("documento")
                    .replaceAll("[\\\\/\\r\\n\\x00-\\x1f]", "_");
            if (name.length()>255) name=name.substring(name.length()-255);
            return documents.save(new DriverDocument(driverId, licenseId, name, type, bytes));
        } catch (IOException e) { throw new InvalidRequestException("Não foi possível ler o arquivo"); }
    }
    private boolean starts(byte[] data, byte[] prefix) {
        return data.length>=prefix.length && Arrays.equals(Arrays.copyOf(data, prefix.length), prefix);
    }
}
