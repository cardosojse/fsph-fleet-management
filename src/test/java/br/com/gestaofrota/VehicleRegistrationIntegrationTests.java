package br.com.gestaofrota;

import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.application.services.FuelingService;
import br.com.gestaofrota.application.services.PrimeFuelStationService;
import br.com.gestaofrota.application.services.VehicleDocumentService;
import br.com.gestaofrota.domain.enums.FuelType;
import br.com.gestaofrota.domain.enums.Permission;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.enums.VehicleDocumentType;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.User;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import br.com.gestaofrota.infra.repositories.VehicleRepository;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class VehicleRegistrationIntegrationTests extends PostgresIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SectorRepository sectors;
    @Autowired private UserRepository users;
    @Autowired private VehicleRepository vehicles;
    @Autowired private DriverService drivers;
    @Autowired private VehicleDocumentService documents;
    @Autowired private PrimeFuelStationService stations;
    @Autowired private FuelingService fuelings;

    @Test
    void preservesAdditionalMainFieldsWhenThePublishedClientEditsOperationalFields() throws Exception {
        Map<String, Object> data = request(randomPlate());
        data.put("year", 2024);
        data.put("fuelType", "DIESEL");
        data.put("category", "Van");
        data.put("notes", "Veículo de apoio");
        MvcResult created = mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(data)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.year").value(2024)).andReturn();
        UUID vehicleId = id(created);
        data.remove("year");
        data.remove("fuelType");
        data.remove("category");
        data.remove("notes");
        data.put("model", "Van atualizada");
        mvc.perform(put("/api/v1/vehicles/{id}", vehicleId).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(data)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.model").value("Van atualizada"))
                .andExpect(jsonPath("$.year").value(2024)).andExpect(jsonPath("$.fuelType").value("DIESEL"))
                .andExpect(jsonPath("$.category").value("Van")).andExpect(jsonPath("$.notes").value("Veículo de apoio"));
        data.put("year", 1899);
        mvc.perform(put("/api/v1/vehicles/{id}", vehicleId).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(data)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT year FROM vehicles WHERE id = ?", Integer.class, vehicleId)).isEqualTo(2024);
    }

    @Test
    void createsListsReadsAndEditsThePersistedVehicleWithOptionalSector() throws Exception {
        Sector originalSector = sector();
        Sector newSector = sector();
        String plate = randomPlate();
        Map<String, Object> request = request(plate);
        request.put("sectorId", originalSector.getId());
        request.put("plate", "  " + formattedPlate(plate).toLowerCase() + "  ");
        request.put("model", "  Van executiva  ");
        request.put("usageType", "  Transporte institucional  ");

        MvcResult created = mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plate").value(plate))
                .andExpect(jsonPath("$.model").value("Van executiva"))
                .andExpect(jsonPath("$.usageType").value("Transporte institucional"))
                .andExpect(jsonPath("$.sectorId").value(originalSector.getId().toString()))
                .andExpect(jsonPath("$.sectorName").value(originalSector.getName()))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.inMaintenance").value(false))
                .andExpect(jsonPath("$.available").value(true))
                .andReturn();
        UUID id = id(created);
        assertThat(created.getResponse().getHeader("Location")).isEqualTo("/api/v1/vehicles/" + id);
        assertThat(jdbc.queryForObject("SELECT plate FROM vehicles WHERE id = ?", String.class, id)).isEqualTo(plate);
        assertThat(jdbc.queryForObject("SELECT sector_id FROM vehicles WHERE id = ?", UUID.class, id))
                .isEqualTo(originalSector.getId());
        assertThat(jdbc.queryForObject("SELECT current_odometer_km FROM vehicles WHERE id = ?", Long.class, id))
                .isEqualTo(2500L);

        mvc.perform(get("/api/v1/vehicles").with(user(manager())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == '" + id + "')].plate").value(plate));
        assertAvailable(id, true);
        mvc.perform(get("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.capacity").value(8));

        Map<String, Object> update = request(plate);
        update.put("sectorId", newSector.getId());
        update.put("model", "Van revisada");
        update.put("currentOdometerKm", 2600L);
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.sectorName").value(newSector.getName()))
                .andExpect(jsonPath("$.model").value("Van revisada"))
                .andExpect(jsonPath("$.currentOdometerKm").value(2600));
        assertThat(jdbc.queryForObject("SELECT sector_id FROM vehicles WHERE id = ?", UUID.class, id))
                .isEqualTo(newSector.getId());

        update.put("sectorId", null);
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(update)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sectorId").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT sector_id FROM vehicles WHERE id = ?", UUID.class, id)).isNull();
    }

    @Test
    void rejectsNormalizedDuplicatePlatesOnCreateAndEditEvenAfterDeactivation() throws Exception {
        String plate = randomPlate();
        UUID first = create(request(plate));
        UUID second = create(request(randomPlate()));
        Map<String, Object> duplicate = request(formattedPlate(plate).toLowerCase());
        mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(duplicate)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("placa")));
        mvc.perform(put("/api/v1/vehicles/{id}", second).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(duplicate)))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/vehicles/{id}", first).with(user(manager())))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(duplicate)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("placa")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vehicles WHERE plate = ?", Integer.class, plate)).isEqualTo(1);
    }

    @Test
    void concurrentRegistrationsKeepExactlyOneVehicleForTheSameNormalizedPlate() throws Exception {
        String plate = randomPlate();
        byte[] firstRequest = mapper.writeValueAsBytes(request(plate));
        byte[] secondRequest = mapper.writeValueAsBytes(request(formattedPlate(plate).toLowerCase()));
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> createStatus(firstRequest));
        CompletableFuture<Integer> second = CompletableFuture.supplyAsync(() -> createStatus(secondRequest));
        assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vehicles WHERE plate = ?", Integer.class, plate)).isEqualTo(1);
    }

    @Test
    void rejectsMissingAndInvalidFieldsWithoutPersistingAVehicle() throws Exception {
        int before = jdbc.queryForObject("SELECT count(*) FROM vehicles", Integer.class);
        for (String field : List.of("plate", "model", "capacity", "usageType", "currentOdometerKm")) {
            Map<String, Object> missing = request(randomPlate());
            missing.remove(field);
            mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(missing)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.violations[?(@.field == '" + field + "')]").isNotEmpty());
        }
        List<Map.Entry<String, Object>> invalidValues = List.of(
                Map.entry("plate", "ABC_1234"), Map.entry("plate", "ABC12"),
                Map.entry("plate", "ABC--1234"), Map.entry("plate", "AB-C1234"),
                Map.entry("plate", "ABCDEFGHIJK"), Map.entry("plate", "   "),
                Map.entry("model", "   "), Map.entry("model", "x".repeat(151)),
                Map.entry("usageType", "   "), Map.entry("usageType", "x".repeat(51)),
                Map.entry("capacity", 0), Map.entry("capacity", -1), Map.entry("capacity", 5.9),
                Map.entry("capacity", 2_147_483_648L), Map.entry("currentOdometerKm", -1L),
                Map.entry("currentOdometerKm", 2500.8),
                Map.entry("currentOdometerKm", new java.math.BigInteger("9223372036854775808")));
        for (Map.Entry<String, Object> invalid : invalidValues) {
            Map<String, Object> request = request(randomPlate());
            request.put(invalid.getKey(), invalid.getValue());
            mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(request)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").isNotEmpty());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vehicles", Integer.class)).isEqualTo(before);
    }

    @Test
    void rejectsUnknownSectorAndOdometerRegressionWithoutChangingTheVehicle() throws Exception {
        String plate = randomPlate();
        Map<String, Object> invalidSector = request(plate);
        invalidSector.put("sectorId", UUID.randomUUID());
        mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(invalidSector)))
                .andExpect(status().isNotFound());
        assertThat(vehicles.existsByPlateIgnoreCase(plate)).isFalse();
        UUID id = create(request(plate));
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(invalidSector)))
                .andExpect(status().isNotFound());
        Map<String, Object> regression = request(plate);
        regression.put("currentOdometerKm", 2499L);
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(regression)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").isNotEmpty());
        regression.put("capacity", 0);
        regression.put("currentOdometerKm", 2600L);
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(regression)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT current_odometer_km FROM vehicles WHERE id = ?", Long.class, id))
                .isEqualTo(2500L);
        assertThat(jdbc.queryForObject("SELECT capacity FROM vehicles WHERE id = ?", Integer.class, id)).isEqualTo(8);
    }

    @Test
    void maintenanceAndDeactivationRemoveTheVehicleFromAvailableResults() throws Exception {
        UUID id = create(request(randomPlate()));
        var vehicle = vehicles.findById(id).orElseThrow();
        vehicle.startMaintenance();
        vehicles.saveAndFlush(vehicle);
        assertAvailable(id, false);
        mvc.perform(get("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inMaintenance").value(true))
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(delete("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isConflict());
        vehicle = vehicles.findById(id).orElseThrow();
        vehicle.finishMaintenance();
        vehicles.saveAndFlush(vehicle);
        assertAvailable(id, true);
        mvc.perform(delete("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isNoContent());
        assertAvailable(id, false);
        mvc.perform(get("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(request(randomPlate()))))
                .andExpect(status().isConflict());
    }

    @Test
    void editingAndDeactivationPreserveDocumentFuelingAndCompletedTripHistory() throws Exception {
        String plate = randomPlate();
        UUID id = create(request(plate));
        Sector sector = sector();
        User motorist = users.saveAndFlush(new User(sector, "Motorista historico", UUID.randomUUID() + "@example.test", "hash", UserRole.MOTORISTA));
        var driver = drivers.create(motorist.getId());
        var document = documents.register(id, VehicleDocumentType.LICENSING, "CRLV-2026", LocalDate.now().minusDays(1), LocalDate.now().plusYears(1));
        var station = stations.create("Posto historico " + UUID.randomUUID(),
                Long.toString(ThreadLocalRandom.current().nextLong(10_000_000_000_000L, 99_999_999_999_999L)), "Aracaju", "SE", "Rua A, 1");
        // The operational allocation authorizes this driver to register the historical fueling.
        jdbc.update("""
                INSERT INTO routes (id, vehicle_id, driver_id, created_by_user_id, planned_start_at, planned_duration_minutes, planned_return_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, 60, CURRENT_TIMESTAMP + INTERVAL '1 hour')
                """, UUID.randomUUID(), id, driver.getId(), motorist.getId());
        var fueling = fuelings.register(motorist.getId(), id, station.getId(), LocalDate.now(), 2600,
                new BigDecimal("10.000"), new BigDecimal("60.00"), FuelType.GASOLINE);
        UUID tripId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO trips (id, vehicle_id, driver_id, started_at, ended_at, initial_odometer_km, final_odometer_km, status)
                VALUES (?, ?, ?, CURRENT_TIMESTAMP - INTERVAL '2 hours', CURRENT_TIMESTAMP - INTERVAL '1 hour', 2500, 2550, 'COMPLETED')
                """, tripId, id, driver.getId());
        var documentsBefore = jdbc.queryForList("SELECT * FROM vehicle_documents WHERE vehicle_id = ?", id);
        var fuelingsBefore = jdbc.queryForList("SELECT * FROM fuelings WHERE vehicle_id = ?", id);
        var tripsBefore = jdbc.queryForList("SELECT * FROM trips WHERE vehicle_id = ?", id);

        Map<String, Object> update = request(plate);
        update.put("sectorId", sector.getId());
        update.put("model", "Veiculo atualizado");
        update.put("currentOdometerKm", 2600L);
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(update)))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/vehicles/{id}", id).with(user(manager())))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT is_active FROM vehicles WHERE id = ?", Boolean.class, id)).isFalse();
        assertThat(jdbc.queryForList("SELECT * FROM vehicle_documents WHERE vehicle_id = ?", id)).isEqualTo(documentsBefore);
        assertThat(jdbc.queryForList("SELECT * FROM fuelings WHERE vehicle_id = ?", id)).isEqualTo(fuelingsBefore);
        assertThat(jdbc.queryForList("SELECT * FROM trips WHERE vehicle_id = ?", id)).isEqualTo(tripsBefore);
        assertThat(jdbc.queryForList("SELECT action FROM audit_logs WHERE resource_type = 'VEHICLE' AND resource_id = ? ORDER BY action",
                String.class, id.toString())).containsExactly("VEHICLE_CREATED", "VEHICLE_DEACTIVATED", "VEHICLE_UPDATED");
        assertThat(fuelings.find(fueling.getId()).getVehicle().getId()).isEqualTo(id);
        mvc.perform(get("/api/v1/vehicles/{id}/documents/{documentId}", id, document.getId()).with(user(manager())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.documentNumber").value("CRLV-2026"));
        assertAvailable(id, false);
    }

    @Test
    void requiresAuthenticationAndExistingReadWritePermissions() throws Exception {
        UUID id = create(request(randomPlate()));
        byte[] body = mapper.writeValueAsBytes(request(randomPlate()));
        AuthenticatedUser reader = principal(UserRole.GESTOR_FROTA, Set.of(Permission.VEHICLES_READ));
        AuthenticatedUser unrelated = principal(UserRole.EMPLOYEE, Set.of(Permission.USERS_READ));
        AuthenticatedUser motorist = principal(UserRole.MOTORISTA, Set.of(Permission.VEHICLES_READ));
        mvc.perform(post("/api/v1/vehicles").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/vehicles")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/vehicles/{id}", id).with(user(reader))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/vehicles").with(user(reader)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/vehicles/{id}", id).with(user(reader)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/vehicles/{id}", id).with(user(reader))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/vehicles/{id}", id).with(user(unrelated))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/vehicles").with(user(motorist))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT is_active FROM vehicles WHERE id = ?", Boolean.class, id)).isTrue();
    }

    private UUID create(Map<String, Object> request) throws Exception {
        return id(mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(request)))
                .andExpect(status().isCreated()).andReturn());
    }

    private int createStatus(byte[] request) {
        try {
            return mvc.perform(post("/api/v1/vehicles").with(user(manager()))
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andReturn().getResponse().getStatus();
        } catch (Exception exception) {
            throw new IllegalStateException("Vehicle registration request failed", exception);
        }
    }

    private UUID id(MvcResult result) throws Exception {
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    private void assertAvailable(UUID id, boolean expected) throws Exception {
        mvc.perform(get("/api/v1/vehicles/available").with(user(manager())))
                .andExpect(status().isOk())
                .andExpect(expected ? jsonPath("$[?(@.id == '" + id + "')]").isNotEmpty()
                        : jsonPath("$[?(@.id == '" + id + "')]").isEmpty());
    }

    private Map<String, Object> request(String plate) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plate", plate);
        body.put("model", "Van institucional");
        body.put("capacity", 8);
        body.put("usageType", "Transporte");
        body.put("currentOdometerKm", 2500L);
        return body;
    }

    private Sector sector() { return sectors.saveAndFlush(new Sector("Cadastro veicular " + UUID.randomUUID())); }
    private String randomPlate() { return UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase(); }
    private String formattedPlate(String plate) { return plate.substring(0, 3) + "-" + plate.substring(3); }
    private AuthenticatedUser manager() { return principal(UserRole.GESTOR_FROTA, Set.of(Permission.VEHICLES_READ, Permission.VEHICLES_WRITE)); }
    private AuthenticatedUser principal(UserRole role, Set<Permission> permissions) {
        User actor = users.saveAndFlush(new User(sector(), "Gestor de veiculos",
                "gestor-" + UUID.randomUUID() + "@example.test", "test-hash", role));
        return new AuthenticatedUser(actor.getId(), actor.getSector().getId(), actor.getName(),
                actor.getEmail(), "", role, true, permissions);
    }
}
