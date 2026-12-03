package br.com.gestaofrota;

import br.com.gestaofrota.api.v1.controllers.SvoGeneralReportController;
import br.com.gestaofrota.application.reports.*;
import br.com.gestaofrota.domain.enums.*;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayInputStream;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ReportSnapshotPersistenceIntegrationTests extends PostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired SvoGeneralReportService legacy;
    @Autowired SvoRequestReportService svo;
    @Autowired ReportGenerationService generator;
    @Autowired ReportValidator validator;
    @Autowired ReportSnapshotStore store;

    private AuthenticatedUser actor() {
        return new AuthenticatedUser(UUID.randomUUID(), null,"SVO","svo@test.com","",UserRole.GESTOR_SVO,true,Set.of(Permission.SVO_REQUESTS_READ));
    }
    @Test
    void svoCanQueryWithoutFleetPermissionsAndDownloadAfterControllerAndStoreRecreation() throws Exception {
        var actor=actor();
        var response=mvc.perform(get("/api/v1/reports/svo/general").with(user(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sections.length()").value(2))
                .andExpect(jsonPath("$.sections[0].title").value("Triagem do SVO"))
                .andReturn().getResponse().getContentAsString();
        var id=UUID.fromString(mapper.readTree(response).get("snapshotId").asString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM report_snapshots WHERE id=?",Integer.class,id)).isEqualTo(1);
        var restartedStore=new ReportSnapshotStore(jdbc,mapper);
        var restartedController=new SvoGeneralReportController(legacy,validator,generator,restartedStore,svo);
        assertThat(restartedController.download("pdf",id,actor).getBody()).startsWith("%PDF-".getBytes());
        assertThat(restartedController.download("excel",id,actor).getBody()).startsWith(new byte[]{80,75});
        assertThatThrownBy(() -> restartedController.download("pdf",id,actor())).isInstanceOf(ResourceNotFoundException.class);
        var reduced = new AuthenticatedUser(actor.id(), actor.sectorId(), actor.name(), actor.email(), "",
                actor.role(), true, Set.of(Permission.FUELINGS_READ));
        assertThatThrownBy(() -> restartedController.download("pdf",id,reduced)).isInstanceOf(ResourceNotFoundException.class);
        jdbc.update("UPDATE report_snapshots SET expires_at=now()-interval '1 second' WHERE id=?",id);
        assertThatThrownBy(() -> restartedController.download("pdf",id,actor)).isInstanceOf(ResourceNotFoundException.class);
    }
    @Test
    void svoIndicatorsDoNotRequireOrdinaryTripPermissions() throws Exception {
        for(var indicator:List.of("triage","daily-requests")) {
            mvc.perform(get("/api/v1/reports/svo/"+indicator).with(user(actor())))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.context").value(org.hamcrest.Matchers.containsString("óbito")));
        }
    }

    @Test
    void fleetAliasesKeepPersistedSnapshotsSeparateFromSvoAndOtherIndicators() throws Exception {
        var manager = new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "Frota", "fleet@test.com", "",
                UserRole.GESTOR_FROTA, true, Set.of(Permission.VEHICLES_READ, Permission.TRIPS_READ));
        var response = mvc.perform(get("/api/v1/reports/fleet/availability").with(user(manager)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var id = UUID.fromString(mapper.readTree(response).get("snapshotId").asString());
        assertThat(jdbc.queryForObject("SELECT namespace FROM report_snapshots WHERE id=?", String.class, id))
                .isEqualTo("fleet-status:fleet");

        var excel = mvc.perform(get("/api/v1/reports/fleet/availability/excel")
                        .param("snapshotId", id.toString()).with(user(manager)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(excel))) {
            assertThat(workbook.getSheetAt(0).getRow(2).getCell(0).getStringCellValue())
                    .contains("Gestão de Frotas");
        }
        for (var path : List.of("/api/v1/reports/svo/availability/pdf", "/api/v1/reports/fleet/fleet-status/pdf")) {
            mvc.perform(get(path).param("snapshotId", id.toString()).with(user(manager)))
                    .andExpect(status().isNotFound());
        }
        var transferred = new AuthenticatedUser(manager.id(), UUID.randomUUID(), manager.name(), manager.email(), "",
                manager.role(), true, manager.permissions());
        mvc.perform(get("/api/v1/reports/fleet/availability/pdf").param("snapshotId", id.toString())
                        .with(user(transferred)))
                .andExpect(status().isNotFound());
    }

    @Test
    void operationDownloadRevalidatesThePermissionsUsedToCreateTheSnapshot() throws Exception {
        var original = actor();
        var response = mvc.perform(get("/api/v1/reports/svo/triage").with(user(original)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var id = mapper.readTree(response).get("snapshotId").asString();
        var differentPermissions = new AuthenticatedUser(original.id(), original.sectorId(), original.name(),
                original.email(), "", UserRole.GESTOR_FROTA, true,
                Set.of(Permission.TRIP_REQUESTS_READ, Permission.TRIPS_READ));

        mvc.perform(get("/api/v1/reports/svo/triage/pdf").param("snapshotId", id)
                        .with(user(differentPermissions)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/reports/svo/triage/excel").param("snapshotId", id)
                        .with(user(original)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/fleet/triage/excel").param("snapshotId", id)
                        .with(user(original)))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorKeepsTheDeployedEightPanelContractAndCanExplicitlySelectSvoRequests() throws Exception {
        var admin = new AuthenticatedUser(UUID.randomUUID(), null, "Admin", "admin.report@test.com", "",
                UserRole.ADMIN, true, EnumSet.allOf(Permission.class));
        var legacyResponse = mvc.perform(get("/api/v1/reports/svo/general").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sections.length()").value(8))
                .andExpect(jsonPath("$.sections[1].title").value("Triagem e alocação"))
                .andReturn().getResponse().getContentAsString();
        var legacyId = mapper.readTree(legacyResponse).get("snapshotId").asString();
        mvc.perform(get("/api/v1/reports/svo/general").param("source", "svo").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sections.length()").value(2))
                .andExpect(jsonPath("$.sections[0].title").value("Triagem do SVO"));
        mvc.perform(get("/api/v1/reports/svo/triage").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Triagem e alocação"));
        mvc.perform(get("/api/v1/reports/svo/triage").param("source", "svo").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Triagem do SVO"));
        mvc.perform(get("/api/v1/reports/svo/daily-requests").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Solicitações por dia"));
        mvc.perform(get("/api/v1/reports/svo/daily-requests").param("source", "svo").with(user(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Solicitações do SVO por dia"));
        var svoOnly = new AuthenticatedUser(admin.id(), admin.sectorId(), admin.name(), admin.email(), "",
                UserRole.GESTOR_SVO, true, Set.of(Permission.SVO_REQUESTS_READ));
        mvc.perform(get("/api/v1/reports/svo/general/pdf").param("snapshotId", legacyId).with(user(svoOnly)))
                .andExpect(status().isNotFound());
    }

    @Test
    void fleetAliasesUseFleetSourcesAndRejectSvoOnlyPermissionsAndInvalidSources() throws Exception {
        var svoOnly = actor();
        var fleetOnly = new AuthenticatedUser(UUID.randomUUID(), null, "Frota", "fleet.source@test.com", "",
                UserRole.GESTOR_FROTA, true, Set.of(Permission.TRIP_REQUESTS_READ, Permission.TRIPS_READ));
        for (var indicator : List.of("triage", "daily-requests")) {
            var path = "/api/v1/reports/fleet/" + indicator;
            for (var source : List.of("auto", "svo")) {
                mvc.perform(get(path).param("source", source).with(user(svoOnly)))
                        .andExpect(status().isForbidden());
            }
            mvc.perform(get(path + "/pdf").param("snapshotId", UUID.randomUUID().toString()).with(user(svoOnly)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).param("source", "svo").with(user(fleetOnly)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.title").value(
                            indicator.equals("triage") ? "Triagem e alocação" : "Solicitações por dia"));
            mvc.perform(get("/api/v1/reports/svo/" + indicator).param("source", "svo").with(user(fleetOnly)))
                    .andExpect(status().isForbidden());
        }
        for (var path : List.of("general", "triage", "daily-requests")) {
            mvc.perform(get("/api/v1/reports/svo/" + path).param("source", "invalid").with(user(svoOnly)))
                    .andExpect(status().isBadRequest());
        }
    }
}
