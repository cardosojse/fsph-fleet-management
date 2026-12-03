package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.errors.RestAccessDeniedHandler;
import br.com.gestaofrota.api.v1.errors.RestAuthenticationEntryPoint;
import br.com.gestaofrota.application.services.DriverDocumentService;
import br.com.gestaofrota.domain.enums.DriverDocumentType;
import br.com.gestaofrota.domain.enums.Permission;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.DriverDocument;
import br.com.gestaofrota.infra.security.SecurityConfig;
import br.com.gestaofrota.infra.security.jwt.JwtService;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import br.com.gestaofrota.infra.security.services.CustomUserDetailsService;
import br.com.gestaofrota.infra.security.services.RevokedTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DriverDocumentController.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class DriverDocumentControllerAuthorizationTests {
    @Autowired private MockMvc mvc;
    @MockitoBean private DriverDocumentService documents;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private RevokedTokenService revokedTokenService;
    @MockitoBean private CustomUserDetailsService customUserDetailsService;

    @Test
    void blocksAnonymousAndUsersWithoutDocumentReadPermission() throws Exception {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        String url = "/api/v1/drivers/" + driverId + "/documents/" + documentId + "/content";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).with(user("funcionario").authorities(() -> "USERS_READ")))
                .andExpect(status().isForbidden());
        mvc.perform(get(url).with(user("editor").authorities(() -> "DRIVERS_WRITE")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(documents);
    }

    @Test
    void readerDownloadsAttachmentWithPrivateNoStoreHeaders() throws Exception {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        byte[] bytes = "%PDF-1.4\n%%EOF".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        when(documents.download(driverId, documentId))
                .thenReturn(new DriverDocumentService.DownloadedDriverDocument("cnh.pdf", "application/pdf", bytes));
        mvc.perform(get("/api/v1/drivers/{driverId}/documents/{documentId}/content", driverId, documentId)
                        .with(user("leitor").authorities(() -> "DRIVERS_READ")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(bytes))
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment;")));
    }

    @Test
    void readersCannotUploadOrReplaceAndUnauthorizedServicesAreNeverCalled() throws Exception {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "cnh.pdf", "application/pdf", new byte[]{1});
        mvc.perform(multipart("/api/v1/drivers/{id}/documents", driverId).file(file).param("type", "CNH")
                        .with(user("leitor").authorities(() -> "DRIVERS_READ")))
                .andExpect(status().isForbidden());
        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/v1/drivers/{id}/documents/{documentId}", driverId, documentId).file(file)
                        .with(user("leitor").authorities(() -> "DRIVERS_READ")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(documents);
    }

    @Test
    void writersUploadWithAuthenticatedAuditIdentityAndMetadataDoesNotExposeBytes() throws Exception {
        UUID driverId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        AuthenticatedUser actor = new AuthenticatedUser(UUID.randomUUID(), null, "Gestor", "gestor@example.test", "",
                UserRole.GESTOR_FROTA, true, Set.of(Permission.DRIVERS_READ, Permission.DRIVERS_WRITE));
        Driver driver = mock(Driver.class);
        when(driver.getId()).thenReturn(driverId);
        DriverDocument document = new DriverDocument(driver, DriverDocumentType.CNH, "cnh.pdf", "application/pdf",
                100, "a".repeat(64), 1, null, actor.id());
        ReflectionTestUtils.setField(document, "id", documentId);
        MockMultipartFile file = new MockMultipartFile("file", "cnh.pdf", "application/pdf", new byte[]{1});
        when(documents.register(eq(driverId), eq(DriverDocumentType.CNH), any(), eq(actor.id()))).thenReturn(document);
        when(documents.list(driverId)).thenReturn(List.of(document));

        mvc.perform(multipart("/api/v1/drivers/{id}/documents", driverId).file(file).param("type", "CNH").with(user(actor)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/drivers/" + driverId + "/documents/" + documentId))
                .andExpect(jsonPath("$.uploadedBy").value(actor.id().toString()))
                .andExpect(jsonPath("$.content").doesNotExist());
        String json = mvc.perform(get("/api/v1/drivers/{id}/documents", driverId).with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(json).doesNotContain("file_content", "password", "sha256");
    }
}
