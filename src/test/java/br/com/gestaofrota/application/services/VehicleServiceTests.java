package br.com.gestaofrota.application.services;

import br.com.gestaofrota.domain.exceptions.AssignmentProviderUnavailableException;
import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.models.Driver;
import br.com.gestaofrota.domain.models.Vehicle;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.VehicleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VehicleServiceTests {
    @Mock private VehicleRepository vehicles;
    @Mock private SectorRepository sectors;
    @Mock private DriverRepository drivers;
    @Mock private VehicleAssignmentQuery assignments;
    @Mock private Driver driver;
    @Mock private Vehicle assignedVehicle;
    @Mock private Vehicle inactiveVehicle;

    private UUID userId;
    private UUID driverId;
    private UUID assignedVehicleId;
    private VehicleService service;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        driverId = UUID.randomUUID();
        assignedVehicleId = UUID.randomUUID();
        service = new VehicleService(vehicles, sectors, drivers, Optional.of(assignments));
    }

    @Test
    void listsOnlyActiveLinkedVehiclesForDriverResolvedFromAuthenticatedUser() {
        when(drivers.findByUserId(userId)).thenReturn(Optional.of(driver));
        when(driver.isActive()).thenReturn(true);
        when(driver.getId()).thenReturn(driverId);
        when(assignedVehicle.isActive()).thenReturn(true);
        when(assignedVehicle.getId()).thenReturn(assignedVehicleId);
        when(inactiveVehicle.isActive()).thenReturn(false);
        when(assignments.findActiveVehiclesForDriver(driverId)).thenReturn(List.of(assignedVehicle, inactiveVehicle));
        when(vehicles.findAllWithSectorByIdIn(argThat(ids -> ids.equals(List.of(assignedVehicleId)))))
                .thenReturn(List.of(assignedVehicle));

        List<Vehicle> result = service.assignedToUser(userId);

        assertEquals(List.of(assignedVehicle), result);
        verify(drivers).findByUserId(userId);
        verify(assignments).findActiveVehiclesForDriver(driverId);
        verify(vehicles).findAllWithSectorByIdIn(List.of(assignedVehicleId));
    }

    @Test
    void failsExplicitlyWhenOfficialAssignmentProviderIsMissing() {
        service = new VehicleService(vehicles, sectors, drivers, Optional.empty());
        when(drivers.findByUserId(userId)).thenReturn(Optional.of(driver));
        when(driver.isActive()).thenReturn(true);
        assertThrows(AssignmentProviderUnavailableException.class, () -> service.assignedToUser(userId));
        verifyNoInteractions(assignments, vehicles);
    }

    @Test
    void validatesRegistrationEvenWhenCalledOutsideTheHttpController() {
        assertThrows(InvalidRequestException.class, () -> service.create(null, null, "Van", 8, "Transporte", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC1234", null, 8, "Transporte", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC1234", " ", 8, "Transporte", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC1234", "Van", 0, "Transporte", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC1234", "Van", 8, " ", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC1234", "Van", 8, "Transporte", -1));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "A-BC1234", "Van", 8, "Transporte", 0));
        assertThrows(InvalidRequestException.class, () -> service.create(null, "ABC--1234", "Van", 8, "Transporte", 0));
        verifyNoInteractions(vehicles, sectors);
    }

    @Test
    void mapsConcurrentUniquePlateViolationToTheSameFriendlyConflict() {
        when(vehicles.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate",
                new ConstraintViolationException("duplicate", new SQLException("duplicate", "23505"),
                        "ux_vehicles_plate_normalized")));

        ConflictException conflict = assertThrows(ConflictException.class,
                () -> service.create(null, " abc-1234 ", " Van ", 8, " Transporte ", 0));

        assertEquals("Já existe um veículo com esta placa", conflict.getMessage());
        verify(vehicles).existsByPlateIgnoreCase("ABC1234");
    }

    @Test
    void doesNotMisreportOtherDatabaseConflictsAsDuplicatePlates() {
        DataIntegrityViolationException failure = new DataIntegrityViolationException("another constraint");
        when(vehicles.saveAndFlush(any())).thenThrow(failure);
        assertSame(failure, assertThrows(DataIntegrityViolationException.class,
                () -> service.create(null, "ABC1234", "Van", 8, "Transporte", 0)));
    }

    @Test
    void locksVehicleBeforeChangingOperationalStateAndNeverDeletesHistory() {
        Vehicle vehicle = new Vehicle(null, "ABC1234", "Van", 8, "Transporte", 200);
        UUID id = UUID.randomUUID();
        when(vehicles.lockById(id)).thenReturn(Optional.of(vehicle));

        service.deactivate(id);

        assertFalse(vehicle.isActive());
        assertFalse(vehicle.isAvailableForAllocation());
        verify(vehicles).lockById(id);
        verifyNoMoreInteractions(vehicles);
    }

    @Test
    void entityUpdateCannotBypassOdometerMonotonicityOrPartiallyChangeProfile() {
        Vehicle vehicle = new Vehicle(null, "ABC1234", "Van", 8, "Transporte", 200);

        assertThrows(ConflictException.class,
                () -> vehicle.update(null, "DEF5678", "Outro", 5, "Administrativo", 199));

        assertEquals("ABC1234", vehicle.getPlate());
        assertEquals(200, vehicle.getCurrentOdometerKm());
    }
}
