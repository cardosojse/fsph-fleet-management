package br.com.gestaofrota;

import br.com.gestaofrota.application.services.*;
import br.com.gestaofrota.domain.enums.FuelType;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.UnauthorizedAccessException;
import br.com.gestaofrota.domain.models.*;
import br.com.gestaofrota.infra.repositories.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Transactional
class DynamicVehicleAssignmentsIntegrationTests extends PostgresIntegrationTest {
    @Autowired private SectorRepository sectors;
    @Autowired private UserRepository users;
    @Autowired private DriverRepository drivers;
    @Autowired private VehicleRepository vehicles;
    @Autowired private RouteRepository routes;
    @Autowired private TripRepository trips;
    @Autowired private PrimeFuelStationRepository stations;
    @Autowired private FuelingRepository fuelings;
    @Autowired private VehicleAssignmentQuery assignments;
    @Autowired private TripVehicleAuthorization authorization;
    @Autowired private VehicleService vehicleService;
    @Autowired private TripService tripService;
    @Autowired private FuelingService fuelingService;

    @Test
    void plannedAndInProgressAllocationsWorkAcrossSectorsWithoutMissingProvider() {
        Fixture f = fixture();
        Route planned = route(f.vehicle(), f.driver());
        assertThat(vehicleService.assignedToUser(f.user().getId())).extracting(Vehicle::getId)
                .containsExactly(f.vehicle().getId());
        assertThat(register(f.user(), f.vehicle()).getVehicle().getId()).isEqualTo(f.vehicle().getId());
        planned.start(f.vehicle().getCurrentOdometerKm(), Instant.now());
        routes.saveAndFlush(planned);
        assertThat(authorization.isAuthorized(f.driver().getId(), f.vehicle().getId())).isTrue();
        Trip opened = tripService.start(f.user().getId(), f.vehicle().getId(), f.vehicle().getCurrentOdometerKm());
        assertThat(assignments.findActiveVehiclesForDriver(f.driver().getId())).hasSize(1);
        tripService.complete(f.user().getId(), opened.getId(), f.vehicle().getCurrentOdometerKm());
    }

    @Test
    void motoristCannotFuelAnUnassignedVehicleOrChangeItsOdometer() {
        Fixture f = fixture();
        route(f.vehicle(), f.driver());
        Vehicle other = vehicle(f.vehicle().getSector());
        assertThatThrownBy(() -> register(f.user(), other)).isInstanceOf(UnauthorizedAccessException.class);
        assertThat(other.getCurrentOdometerKm()).isEqualTo(1000);
        assertThat(fuelings.findByVehicleIdOrderByOdometerKmDescCreatedAtDesc(other.getId())).isEmpty();
    }

    @Test
    void cancelledAndCompletedRoutesDoNotAuthorizeFueling() {
        Fixture f = fixture();
        Route cancelled = route(f.vehicle(), f.driver());
        cancelled.cancel();
        routes.saveAndFlush(cancelled);
        Vehicle completedVehicle = vehicle(f.vehicle().getSector());
        Route completed = route(completedVehicle, f.driver());
        completed.start(1000, Instant.now().minusSeconds(60));
        completed.complete(1000, Instant.now());
        routes.saveAndFlush(completed);
        assertThat(assignments.findActiveVehiclesForDriver(f.driver().getId())).isEmpty();
        assertThatThrownBy(() -> register(f.user(), f.vehicle())).isInstanceOf(UnauthorizedAccessException.class);
    }

    @Test
    void cancelledAllocationCanMoveToAnotherDriverAndSector() {
        Fixture first = fixture();
        Route allocation = route(first.vehicle(), first.driver());
        Fixture replacement = fixture();
        allocation.cancel();
        routes.saveAndFlush(allocation);
        route(first.vehicle(), replacement.driver());
        assertThat(authorization.isAuthorized(first.driver().getId(), first.vehicle().getId())).isFalse();
        assertThat(authorization.isAuthorized(replacement.driver().getId(), first.vehicle().getId())).isTrue();
        assertThatThrownBy(() -> register(first.user(), first.vehicle())).isInstanceOf(UnauthorizedAccessException.class);
        assertThat(register(replacement.user(), first.vehicle()).getRegisteredBy().getId())
                .isEqualTo(replacement.user().getId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"vehicle", "driver", "user", "role"})
    void inactiveOrNonDriverResourcesAreExcluded(String resource) {
        Fixture f = fixture();
        route(f.vehicle(), f.driver());
        switch (resource) {
            case "vehicle" -> { f.vehicle().deactivate(); vehicles.saveAndFlush(f.vehicle()); }
            case "driver" -> { f.driver().deactivate(); drivers.saveAndFlush(f.driver()); }
            case "user" -> { f.user().update(f.user().getSector(), f.user().getName(), f.user().getEmail(), UserRole.MOTORISTA, false); users.saveAndFlush(f.user()); }
            case "role" -> { f.user().update(f.user().getSector(), f.user().getName(), f.user().getEmail(), UserRole.EMPLOYEE, true); users.saveAndFlush(f.user()); }
        }
        assertThat(assignments.findActiveVehiclesForDriver(f.driver().getId())).isEmpty();
        assertThat(authorization.isAuthorized(f.driver().getId(), f.vehicle().getId())).isFalse();
    }

    @Test
    void openTripPreservesItsDriverAllocationUntilCompletion() {
        Fixture f = fixture();
        Trip open = trips.saveAndFlush(new Trip(f.vehicle(), f.driver(), Instant.now().minusSeconds(60), 1000));
        assertThat(authorization.isAuthorized(f.driver().getId(), f.vehicle().getId())).isTrue();
        open.complete(Instant.now(), 1000);
        trips.saveAndFlush(open);
        assertThat(assignments.findActiveVehiclesForDriver(f.driver().getId())).isEmpty();
    }

    @Test
    void managerWithFuelingAuthorityDoesNotRequireDriverAllocation() {
        Fixture f = fixture();
        User manager = users.saveAndFlush(new User(f.user().getSector(), "Gestor", UUID.randomUUID() + "@fsph.test", "hash", UserRole.GESTOR_FROTA));
        assertThat(register(manager, f.vehicle()).getRegisteredBy().getId()).isEqualTo(manager.getId());
    }

    private Fixture fixture() {
        Sector home = sectors.saveAndFlush(new Sector("Pessoas " + UUID.randomUUID()));
        Sector allocation = sectors.saveAndFlush(new Sector("Operação " + UUID.randomUUID()));
        User user = users.saveAndFlush(new User(home, "Motorista", UUID.randomUUID() + "@fsph.test", "hash", UserRole.MOTORISTA));
        Driver driver = drivers.saveAndFlush(new Driver(user));
        return new Fixture(user, driver, vehicle(allocation));
    }

    private Vehicle vehicle(Sector sector) {
        return vehicles.saveAndFlush(new Vehicle(sector, UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase(), "Veículo", 5, "Operacional", 1000));
    }

    private Route route(Vehicle vehicle, Driver driver) {
        return routes.saveAndFlush(new Route(vehicle, driver, driver.getUser(), RouteSchedule.resolve(Instant.now(), 60, null)));
    }

    private Fueling register(User user, Vehicle vehicle) {
        String cnpj = String.format("%014d", ThreadLocalRandom.current().nextLong(1, 100_000_000_000_000L));
        PrimeFuelStation station = stations.saveAndFlush(new PrimeFuelStation("Posto", cnpj, "Aracaju", "SE", "Rua"));
        return fuelingService.register(user.getId(), vehicle.getId(), station.getId(), LocalDate.now(), 1100,
                new BigDecimal("10.000"), new BigDecimal("60.00"), FuelType.GASOLINE);
    }

    private record Fixture(User user, Driver driver, Vehicle vehicle) { }
}
