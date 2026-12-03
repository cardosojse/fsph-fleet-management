package br.com.gestaofrota.application.services;

import br.com.gestaofrota.domain.enums.RouteStatus;
import br.com.gestaofrota.domain.enums.TripStatus;
import br.com.gestaofrota.domain.models.Vehicle;
import br.com.gestaofrota.infra.repositories.RouteRepository;
import br.com.gestaofrota.infra.repositories.TripRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Current operational allocations, without a permanent driver/vehicle or sector binding. */
@Service
@Transactional(readOnly = true)
public class DynamicVehicleAssignments implements VehicleAssignmentQuery, TripVehicleAuthorization {
    private final RouteRepository routes;
    private final TripRepository trips;

    public DynamicVehicleAssignments(RouteRepository routes, TripRepository trips) {
        this.routes = routes;
        this.trips = trips;
    }

    @Override
    public List<Vehicle> findActiveVehiclesForDriver(UUID driverId) {
        var assigned = new LinkedHashMap<UUID, Vehicle>();
        routes.findActiveAllocatedVehicles(driverId, List.of(RouteStatus.PLANNED, RouteStatus.IN_PROGRESS))
                .forEach(vehicle -> assigned.put(vehicle.getId(), vehicle));
        trips.findActiveAllocatedVehicles(driverId, TripStatus.OPEN)
                .forEach(vehicle -> assigned.put(vehicle.getId(), vehicle));
        return List.copyOf(assigned.values());
    }

    @Override
    public boolean isAuthorized(UUID driverId, UUID vehicleId) {
        return findActiveVehiclesForDriver(driverId).stream()
                .anyMatch(vehicle -> vehicle.getId().equals(vehicleId));
    }
}
