package br.com.gestaofrota.application.services;

import br.com.gestaofrota.api.v1.dtos.requests.CreateRouteRequest;
import br.com.gestaofrota.api.v1.dtos.requests.UpdateRouteScheduleRequest;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.Route;
import br.com.gestaofrota.domain.models.Vehicle;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.RouteRepository;
import br.com.gestaofrota.infra.repositories.RouteStopRepository;
import br.com.gestaofrota.infra.repositories.TransportRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import br.com.gestaofrota.infra.repositories.VehicleRepository;
import br.com.gestaofrota.infra.security.models.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RouteServiceTests {
    @Mock private RouteRepository routes;
    @Mock private RouteStopRepository stops;
    @Mock private TransportRepository transports;
    @Mock private VehicleRepository vehicles;
    @Mock private DriverRepository drivers;
    @Mock private UserRepository users;
    @Mock private MaintenanceAvailabilityGuard maintenanceGuard;
    @Mock private Vehicle vehicle;
    @Mock private Driver driver;
    @Mock private Route route;
    @InjectMocks private RouteService service;

    private final UUID vehicleId = UUID.randomUUID();
    private final UUID driverId = UUID.randomUUID();
    private final UUID routeId = UUID.randomUUID();
    private final AuthenticatedUser admin = new AuthenticatedUser(UUID.randomUUID(), null,
            "Administrador", "admin@example.com", "", UserRole.ADMIN, true, Set.of());

    @BeforeEach
    void vehicleIsUnavailable() {
        when(vehicles.lockById(vehicleId)).thenReturn(Optional.of(vehicle));
        when(drivers.lockById(driverId)).thenReturn(Optional.of(driver));
        when(vehicle.getId()).thenReturn(vehicleId);
        doThrow(new ConflictException("Veículo em manutenção não está disponível para viagens ou agendamentos"))
                .when(maintenanceGuard).assertVehicleAvailableForAllocation(vehicleId);
    }

    @Test
    void rejectsPlanningVehicleUnderMaintenance() {
        CreateRouteRequest request = new CreateRouteRequest(vehicleId, driverId, Instant.now(), 60, null);

        assertThrows(ConflictException.class, () -> service.create(admin, request));

        verifyNoInteractions(users);
        verify(routes, never()).saveAndFlush(any());
    }

    @Test
    void rejectsReschedulingPlannedRouteAfterVehicleEntersMaintenance() {
        givenPlannedRoute();
        UpdateRouteScheduleRequest request = new UpdateRouteScheduleRequest(Instant.now(), 60, null);

        assertThrows(ConflictException.class, () -> service.reschedule(admin, routeId, request));

        verify(route, never()).reschedule(any());
        verify(routes, never()).flush();
    }

    @Test
    void rejectsStartingPlannedRouteAfterVehicleEntersMaintenance() {
        givenPlannedRoute();

        assertThrows(ConflictException.class, () -> service.start(admin, routeId, 100));

        verify(route, never()).start(anyLong(), any());
        verifyNoInteractions(stops);
        verify(routes, never()).flush();
    }

    private void givenPlannedRoute() {
        when(routes.lockById(routeId)).thenReturn(Optional.of(route));
        when(route.getVehicle()).thenReturn(vehicle);
        when(route.getDriver()).thenReturn(driver);
        when(driver.getId()).thenReturn(driverId);
    }
}
