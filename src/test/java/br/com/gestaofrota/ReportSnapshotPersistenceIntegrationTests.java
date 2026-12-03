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
}
