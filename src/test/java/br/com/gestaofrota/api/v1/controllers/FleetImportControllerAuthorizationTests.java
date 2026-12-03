package br.com.gestaofrota.api.v1.controllers;

import br.com.gestaofrota.api.v1.errors.RestAccessDeniedHandler;
import br.com.gestaofrota.api.v1.errors.RestAuthenticationEntryPoint;
import br.com.gestaofrota.application.imports.FleetImportService;
import br.com.gestaofrota.application.imports.FleetWorkbook;
import br.com.gestaofrota.infra.security.SecurityConfig;
import br.com.gestaofrota.infra.security.jwt.JwtService;
import br.com.gestaofrota.infra.security.services.CustomUserDetailsService;
import br.com.gestaofrota.infra.security.services.RevokedTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FleetImportController.class)
@ActiveProfiles("test")
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class FleetImportControllerAuthorizationTests {
    @Autowired MockMvc mvc;
    @MockitoBean FleetImportService imports;
    @MockitoBean FleetWorkbook workbook;
    @MockitoBean JwtService jwtService;
    @MockitoBean RevokedTokenService revokedTokens;
    @MockitoBean CustomUserDetailsService users;

    @Test
    void anonymousCannotReadTemplate() throws Exception {
        mvc.perform(get("/api/v1/fleet-imports/template")).andExpect(status().isUnauthorized());
        verifyNoInteractions(imports, workbook);
    }

    @Test
    void fleetWritePermissionsCannotSubstituteForAdministratorRole() throws Exception {
        for (String path : new String[] {"", "/template"}) {
            mvc.perform(get("/api/v1/fleet-imports" + path)
                    .with(user("manager").authorities(() -> "VEHICLES_WRITE", () -> "DRIVERS_WRITE")))
                    .andExpect(status().isForbidden());
        }
        for (String path : new String[] {"/validate", "/report", "/confirm"}) {
            mvc.perform(multipart("/api/v1/fleet-imports" + path)
                    .file(new MockMultipartFile("file", "fleet.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[] {1}))
                    .file(new MockMultipartFile("validationToken", "token".getBytes()))
                    .with(user("manager").authorities(() -> "VEHICLES_WRITE", () -> "DRIVERS_WRITE")))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(imports, workbook);
    }

    @Test
    void administratorCanDownloadTemplate() throws Exception {
        when(workbook.template()).thenReturn(new byte[] {1, 2});
        mvc.perform(get("/api/v1/fleet-imports/template").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        verify(workbook).template();
    }
}
