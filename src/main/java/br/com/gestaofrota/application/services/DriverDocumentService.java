package br.com.gestaofrota.application.services;

import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.RecordStatus;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.domain.exceptions.UnauthorizedAccessException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverDocument;
import br.com.gestaofrota.domain.models.DriverDocumentContent;
import br.com.gestaofrota.infra.repositories.DriverDocumentContentRepository;
import br.com.gestaofrota.infra.repositories.DriverDocumentRepository;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.*;

@Service
public class DriverDocumentService {
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_DOCUMENTS_PER_BATCH = 4;

    private final DriverRepository drivers;
    private final DriverDocumentRepository documents;
    private final DriverDocumentContentRepository contents;

    public DriverDocumentService(DriverRepository drivers, DriverDocumentRepository documents,
                                 DriverDocumentContentRepository contents) {
        this.drivers = drivers;
        this.documents = documents;
        this.contents = contents;
    }

    /** Validate every upload before registration starts; the caller may persist profile and files atomically. */
    public List<PreparedDriverDocument> prepare(List<DriverDocumentType> types, List<MultipartFile> files) {
        List<DriverDocumentType> safeTypes = types == null ? List.of() : types;
        List<MultipartFile> safeFiles = files == null ? List.of() : files;
        if (safeTypes.size() != safeFiles.size()) {
            throw new InvalidRequestException("Informe o tipo correspondente a cada documento anexado");
        }
        if (safeFiles.size() > MAX_DOCUMENTS_PER_BATCH) {
            throw new InvalidRequestException("Anexe no máximo 4 documentos, um de cada tipo");
        }
        Set<DriverDocumentType> seen = EnumSet.noneOf(DriverDocumentType.class);
        List<PreparedDriverDocument> prepared = new ArrayList<>();
        for (int i = 0; i < safeFiles.size(); i++) {
            DriverDocumentType type = safeTypes.get(i);
            if (type == null || !seen.add(type)) {
                throw new InvalidRequestException("Informe um tipo válido e diferente para cada documento");
            }
            prepared.add(prepareFile(type, safeFiles.get(i)));
        }
        return List.copyOf(prepared);
    }

    @Transactional(readOnly = true)
    public List<DriverDocument> list(UUID driverId) {
        ensureDriverExists(driverId);
        return documents.findByDriverIdOrderByCreatedAtDesc(driverId);
    }

    @Transactional(readOnly = true)
    public DriverDocument find(UUID driverId, UUID documentId) {
        ensureDriverExists(driverId);
        return findOwnedDocument(driverId, documentId);
    }

    @Transactional(readOnly = true)
    public DownloadedDriverDocument download(UUID driverId, UUID documentId) {
        DriverDocument document = find(driverId, documentId);
        DriverDocumentContent content = contents.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Arquivo do motorista", documentId));
        return new DownloadedDriverDocument(document.getFilename(), document.getContentType(), content.getContent());
    }

    @Transactional
    public DriverDocument register(UUID driverId, DriverDocumentType type, MultipartFile file, UUID uploadedBy) {
        return storePrepared(driverId, prepare(Collections.singletonList(type), Collections.singletonList(file)), uploadedBy).getFirst();
    }

    /** Participates in an existing registration transaction; no independent commit or filesystem storage. */
    @Transactional
    public List<DriverDocument> storePrepared(UUID driverId, List<PreparedDriverDocument> prepared, UUID uploadedBy) {
        requireActor(uploadedBy);
        Driver driver = lockedDriver(driverId);
        if (prepared == null || prepared.isEmpty()) return List.of();
        Set<DriverDocumentType> seen = EnumSet.noneOf(DriverDocumentType.class);
        if (prepared.size() > MAX_DOCUMENTS_PER_BATCH || prepared.stream()
                .anyMatch(file -> file == null || file.type() == null || !seen.add(file.type()))) {
            throw new InvalidRequestException("Anexe no máximo 4 documentos, um de cada tipo");
        }
        return prepared.stream().map(file -> store(driver, file, uploadedBy)).toList();
    }

    @Transactional
    public DriverDocument replace(UUID driverId, UUID documentId, MultipartFile file, UUID uploadedBy) {
        requireActor(uploadedBy);
        Driver driver = lockedDriver(driverId);
        DriverDocument current = findOwnedDocument(driverId, documentId);
        if (current.getStatus() != RecordStatus.ACTIVE) {
            throw new ConflictException("Este documento já foi substituído. Atualize a versão atual");
        }
        return store(driver, prepareFile(current.getType(), file), uploadedBy);
    }

    private DriverDocument store(Driver driver, PreparedDriverDocument file, UUID uploadedBy) {
        DriverDocument current = documents.findByDriverIdAndTypeAndStatus(driver.getId(), file.type(), RecordStatus.ACTIVE)
                .orElse(null);
        if (current != null) {
            current.replaced();
            // Flush before inserting the replacement because there may be only one active version per type.
            documents.saveAndFlush(current);
        }
        byte[] bytes = file.content();
        DriverDocument document = documents.saveAndFlush(new DriverDocument(driver, file.type(), file.filename(),
                file.contentType(), bytes.length, file.sha256(), current == null ? 1 : current.getRevision() + 1,
                current == null ? null : current.getId(), uploadedBy));
        contents.save(new DriverDocumentContent(document.getId(), bytes));
        return document;
    }

    private PreparedDriverDocument prepareFile(DriverDocumentType type, MultipartFile file) {
        if (type == null) throw new InvalidRequestException("Informe um tipo de documento autorizado");
        if (file == null || file.isEmpty()) throw new InvalidRequestException("Selecione um arquivo não vazio para o documento");
        if (file.getSize() > MAX_FILE_BYTES) throw new InvalidRequestException("Cada documento deve ter no máximo 5 MB");

        String filename = safeFilename(file.getOriginalFilename());
        String extension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String expectedType = switch (extension) {
            case "pdf" -> "application/pdf";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            default -> throw new InvalidRequestException("Formato não permitido. Utilize PDF, JPEG ou PNG");
        };
        String claimedType = file.getContentType();
        if (claimedType == null || !expectedType.equals(claimedType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT))) {
            throw new InvalidRequestException("O tipo do arquivo deve corresponder ao formato PDF, JPEG ou PNG informado");
        }

        byte[] content;
        try (var input = file.getInputStream()) {
            content = input.readNBytes(MAX_FILE_BYTES + 1);
        } catch (IOException exception) {
            throw new InvalidRequestException("Não foi possível ler o documento. Selecione o arquivo novamente");
        }
        if (content.length == 0) throw new InvalidRequestException("Selecione um arquivo não vazio para o documento");
        if (content.length > MAX_FILE_BYTES) throw new InvalidRequestException("Cada documento deve ter no máximo 5 MB");
        if (!hasSignature(expectedType, content)) {
            throw new InvalidRequestException("O conteúdo do arquivo não corresponde ao formato informado");
        }
        return new PreparedDriverDocument(type, filename, expectedType, content, sha256(content));
    }

    private static boolean hasSignature(String contentType, byte[] content) {
        return switch (contentType) {
            case "application/pdf" -> startsWith(content, "%PDF-".getBytes(StandardCharsets.US_ASCII))
                    && new String(content, Math.max(0, content.length - 1024), Math.min(1024, content.length),
                    StandardCharsets.ISO_8859_1).contains("%%EOF");
            case "image/png" -> startsWith(content, new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a})
                    && endsWith(content, new byte[]{0, 0, 0, 0, 0x49, 0x45, 0x4e, 0x44, (byte) 0xae, 0x42, 0x60, (byte) 0x82})
                    && hasReadableImageHeader(content, "png");
            case "image/jpeg" -> startsWith(content, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff})
                    && endsWith(content, new byte[]{(byte) 0xff, (byte) 0xd9})
                    && hasReadableImageHeader(content, "jpeg");
            default -> false;
        };
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (bytes[i] != prefix[i]) return false;
        return true;
    }

    private static boolean endsWith(byte[] bytes, byte[] suffix) {
        if (bytes.length < suffix.length) return false;
        for (int i = 0; i < suffix.length; i++) if (bytes[bytes.length - suffix.length + i] != suffix[i]) return false;
        return true;
    }

    private static boolean hasReadableImageHeader(byte[] bytes, String expectedFormat) {
        // Explicit memory caching avoids ImageIO's optional disk cache. Reading dimensions does not allocate a raster.
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            try {
                if (!expectedFormat.equalsIgnoreCase(reader.getFormatName())) return false;
                reader.setInput(input, true, true);
                return reader.getWidth(0) > 0 && reader.getHeight(0) > 0;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    private static String safeFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) throw new InvalidRequestException("O documento deve possuir nome e extensão");
        String basename = rawFilename.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1);
        String safe = Normalizer.normalize(basename, Normalizer.Form.NFC)
                .replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").strip();
        if (safe.isBlank() || safe.startsWith(".") || safe.lastIndexOf('.') < 1 || safe.length() > 180) {
            throw new InvalidRequestException("Utilize um nome de arquivo com extensão e até 180 caracteres");
        }
        return safe;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }

    private Driver lockedDriver(UUID id) {
        return drivers.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Motorista", id));
    }

    private void ensureDriverExists(UUID id) {
        if (!drivers.existsById(id)) throw new ResourceNotFoundException("Motorista", id);
    }

    private DriverDocument findOwnedDocument(UUID driverId, UUID documentId) {
        return documents.findByIdAndDriverId(documentId, driverId)
                .orElseThrow(() -> new ResourceNotFoundException("Documento do motorista", documentId));
    }

    private void requireActor(UUID uploadedBy) {
        if (uploadedBy == null) throw new UnauthorizedAccessException();
    }

    public record PreparedDriverDocument(DriverDocumentType type, String filename, String contentType,
                                         byte[] content, String sha256) {
        public PreparedDriverDocument { content = content.clone(); }
        @Override public byte[] content() { return content.clone(); }
    }

    public record DownloadedDriverDocument(String filename, String contentType, byte[] content) {
        public DownloadedDriverDocument { content = content.clone(); }
        @Override public byte[] content() { return content.clone(); }
    }
}
