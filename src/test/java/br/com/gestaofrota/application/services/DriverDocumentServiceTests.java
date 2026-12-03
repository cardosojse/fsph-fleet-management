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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DriverDocumentServiceTests {
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    @Mock private DriverRepository drivers;
    @Mock private DriverDocumentRepository documents;
    @Mock private DriverDocumentContentRepository contents;
    private DriverDocumentService service;

    @BeforeEach
    void setUp() { service = new DriverDocumentService(drivers, documents, contents); }

    @Test
    void validatesWholeBatchAndSanitizesFilenameWithoutTouchingPersistence() {
        var file = pdf("C:\\documentos\\cnh\r\n.pdf");
        var prepared = service.prepare(List.of(DriverDocumentType.CNH), List.of(file));
        assertThat(prepared).hasSize(1);
        assertThat(prepared.getFirst().filename()).isEqualTo("cnh__.pdf");
        assertThat(prepared.getFirst().content()).isEqualTo(PDF);
        byte[] copy = prepared.getFirst().content();
        copy[0] = 0;
        assertThat(prepared.getFirst().content()).isEqualTo(PDF);
        assertThat(prepared.getFirst().sha256()).hasSize(64);
        assertThat(service.prepare(null, null)).isEmpty();
        assertThatThrownBy(() -> service.prepare(List.of(DriverDocumentType.CNH), List.of()))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.prepare(List.of(DriverDocumentType.CNH, DriverDocumentType.CNH),
                List.of(pdf("cnh.pdf"), pdf("outra.pdf"))))
                .isInstanceOf(InvalidRequestException.class);
        verifyNoInteractions(drivers, documents, contents);
    }

    @ParameterizedTest
    @MethodSource("invalidFiles")
    void rejectsUnsupportedEmptyOversizedAndSpoofedFiles(MultipartFile file) {
        assertThatThrownBy(() -> service.prepare(List.of(DriverDocumentType.CNH), List.of(file)))
                .isInstanceOf(InvalidRequestException.class);
        verifyNoInteractions(drivers, documents, contents);
    }

    static Stream<MultipartFile> invalidFiles() {
        return Stream.of(
                new MockMultipartFile("file", "cnh.pdf", "application/pdf", new byte[0]),
                new MockMultipartFile("file", "cnh.pdf", "application/pdf", new byte[DriverDocumentService.MAX_FILE_BYTES + 1]),
                new MockMultipartFile("file", "cnh.pdf", "image/png", PDF),
                new MockMultipartFile("file", "cnh.exe", "application/pdf", PDF),
                new MockMultipartFile("file", "cnh.pdf", "application/pdf", "<html>fake</html>".getBytes(StandardCharsets.UTF_8)),
                new MockMultipartFile("file", "cnh.png", "image/png", PDF),
                new MockMultipartFile("file", "cnh.jpg", "image/jpeg", PDF),
                new MockMultipartFile("file", "cnh.png", "image/png", new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a}),
                new MockMultipartFile("file", "cnh.jpg", "image/jpeg", new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xff, (byte) 0xd9}),
                new MockMultipartFile("file", "cnh.pdf", null, PDF),
                new MockMultipartFile("file", "cnh", "application/pdf", PDF)
        );
    }

    @ParameterizedTest
    @MethodSource("readableImages")
    void acceptsRealImagesGeneratedEntirelyInMemory(MultipartFile file) throws IOException {
        var prepared = service.prepare(List.of(DriverDocumentType.IDENTIDADE), List.of(file));
        assertThat(prepared).singleElement().satisfies(document -> {
            assertThat(document.contentType()).isEqualTo(file.getContentType());
            assertThat(document.filename()).isEqualTo(file.getOriginalFilename());
        });
        assertThat(prepared.getFirst().content()).isEqualTo(file.getBytes());
        verifyNoInteractions(drivers, documents, contents);
    }

    static Stream<MultipartFile> readableImages() throws IOException {
        return Stream.of(image("png"), image("jpeg"));
    }

    @Test
    void rejectsImagesWithReadableHeaderButMissingFinalMarker() throws IOException {
        for (String format : List.of("png", "jpeg")) {
            MockMultipartFile complete = image(format);
            byte[] bytes = complete.getBytes();
            MultipartFile truncated = new MockMultipartFile("file", complete.getOriginalFilename(), complete.getContentType(),
                    java.util.Arrays.copyOf(bytes, bytes.length - 2));
            assertThatThrownBy(() -> service.prepare(List.of(DriverDocumentType.IDENTIDADE), List.of(truncated)))
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void checksActualStreamLengthEvenWhenMultipartMetadataLies() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getSize()).thenReturn(1L);
        when(file.getOriginalFilename()).thenReturn("cnh.pdf");
        when(file.getContentType()).thenReturn("application/pdf");
        when(file.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[DriverDocumentService.MAX_FILE_BYTES + 1]));
        assertThatThrownBy(() -> service.prepare(List.of(DriverDocumentType.CNH), List.of(file)))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("5 MB");
        verifyNoInteractions(drivers, documents, contents);
    }

    @Test
    void keepsPreviousVersionAndBinaryWhileStoringReplacement() {
        UUID driverId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID previousId = UUID.randomUUID();
        Driver driver = mock(Driver.class);
        when(driver.getId()).thenReturn(driverId);
        when(drivers.lockById(driverId)).thenReturn(Optional.of(driver));
        DriverDocument previous = new DriverDocument(driver, DriverDocumentType.CNH, "antiga.pdf", "application/pdf",
                PDF.length, "a".repeat(64), 2, null, actorId);
        ReflectionTestUtils.setField(previous, "id", previousId);
        when(documents.findByDriverIdAndTypeAndStatus(driverId, DriverDocumentType.CNH, RecordStatus.ACTIVE))
                .thenReturn(Optional.of(previous));
        when(documents.saveAndFlush(any(DriverDocument.class))).thenAnswer(invocation -> {
            DriverDocument document = invocation.getArgument(0);
            if (document.getId() == null) ReflectionTestUtils.setField(document, "id", UUID.randomUUID());
            return document;
        });

        DriverDocument result = service.register(driverId, DriverDocumentType.CNH, pdf("nova.pdf"), actorId);

        assertThat(previous.getStatus()).isEqualTo(RecordStatus.REPLACED);
        assertThat(result.getStatus()).isEqualTo(RecordStatus.ACTIVE);
        assertThat(result.getPreviousDocumentId()).isEqualTo(previousId);
        assertThat(result.getRevision()).isEqualTo(3);
        assertThat(result.getUploadedBy()).isEqualTo(actorId);
        ArgumentCaptor<DriverDocumentContent> capture = ArgumentCaptor.forClass(DriverDocumentContent.class);
        verify(contents).save(capture.capture());
        assertThat(capture.getValue().getDocumentId()).isEqualTo(result.getId());
        assertThat(capture.getValue().getContent()).isEqualTo(PDF);
        verify(contents, never()).delete(any());
        verify(documents, never()).delete(any());
    }

    @Test
    void preventsCrossDriverDownloadBeforeReadingPrivateBytes() {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        when(drivers.existsById(driverId)).thenReturn(true);
        when(documents.findByIdAndDriverId(documentId, driverId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.download(driverId, documentId)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(contents);
    }

    @Test
    void preventsReplacingHistoricalVersionAndRequiresAuditActor() {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        Driver driver = mock(Driver.class);
        when(drivers.lockById(driverId)).thenReturn(Optional.of(driver));
        DriverDocument previous = new DriverDocument(driver, DriverDocumentType.CNH, "antiga.pdf", "application/pdf",
                PDF.length, "a".repeat(64), 1, null, UUID.randomUUID());
        previous.replaced();
        when(documents.findByIdAndDriverId(documentId, driverId)).thenReturn(Optional.of(previous));
        assertThatThrownBy(() -> service.replace(driverId, documentId, pdf("nova.pdf"), UUID.randomUUID()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.storePrepared(driverId, List.of(), null))
                .isInstanceOf(UnauthorizedAccessException.class);
        verifyNoInteractions(contents);
    }

    private static MockMultipartFile pdf(String filename) {
        return new MockMultipartFile("file", filename, "application/pdf", PDF);
    }

    private static MockMultipartFile image(String format) throws IOException {
        var output = new ByteArrayOutputStream();
        if (!ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, output)) {
            throw new IOException("ImageIO não possui codificador " + format);
        }
        return new MockMultipartFile("file", "documento." + format, "image/" + format, output.toByteArray());
    }
}
