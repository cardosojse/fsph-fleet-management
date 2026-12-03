package br.com.gestaofrota.application.services;

import br.com.gestaofrota.domain.exceptions.ConflictException;
import br.com.gestaofrota.domain.exceptions.AssignmentProviderUnavailableException;
import br.com.gestaofrota.domain.exceptions.InvalidRequestException;
import br.com.gestaofrota.domain.exceptions.ResourceNotFoundException;
import br.com.gestaofrota.domain.models.Sector;
import br.com.gestaofrota.domain.models.Vehicle;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.VehicleRepository;
import org.springframework.data.domain.Sort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Optional;

@Service
public class VehicleService {

    private final VehicleRepository vehicles;
    private final SectorRepository sectors;
    private final DriverRepository drivers;
    private final Optional<VehicleAssignmentQuery> assignments;
    private final AuditLogService auditLogService;

    @org.springframework.beans.factory.annotation.Autowired
    public VehicleService(
            VehicleRepository vehicles,
            SectorRepository sectors,
            DriverRepository drivers,
            Optional<VehicleAssignmentQuery> assignments,
            @org.springframework.beans.factory.annotation.Autowired(required = false) AuditLogService auditLogService
    ) {
        this.vehicles = vehicles;
        this.sectors = sectors;
        this.drivers = drivers;
        this.assignments = assignments;
        this.auditLogService = auditLogService;
    }

    public VehicleService(
            VehicleRepository vehicles,
            SectorRepository sectors,
            DriverRepository drivers,
            Optional<VehicleAssignmentQuery> assignments
    ) {
        this(vehicles, sectors, drivers, assignments, null);
    }

    @Transactional(readOnly = true)
    public List<Vehicle> list() { return vehicles.findAll(Sort.by("plate")); }

    @Transactional(readOnly = true)
    public List<Vehicle> listAvailable() {
        return vehicles.findByActiveTrueAndInMaintenanceFalseOrderByPlateAsc();
    }

    @Transactional(readOnly = true)
    public Vehicle find(UUID id) {
        return vehicles.findById(id).orElseThrow(() -> new ResourceNotFoundException("Veículo", id));
    }

    @Transactional(readOnly = true)
    public List<Vehicle> assignedToUser(UUID authenticatedUserId) {
        var driver = drivers.findByUserId(authenticatedUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Motorista", authenticatedUserId));
        if (!driver.isActive()) {
            throw new ConflictException("Motorista inativo não pode consultar veículos vinculados");
        }
        VehicleAssignmentQuery query = assignments.orElseThrow(AssignmentProviderUnavailableException::new);
        List<UUID> assignedVehicleIds = query.findActiveVehiclesForDriver(driver.getId()).stream()
                .filter(Vehicle::isActive)
                .map(Vehicle::getId)
                .toList();
        if (assignedVehicleIds.isEmpty()) return List.of();
        return vehicles.findAllWithSectorByIdIn(assignedVehicleIds).stream().filter(Vehicle::isActive).toList();
    }

    @Transactional
    public Vehicle create(UUID sectorId, String plate, String model, int capacity, String usageType, long odometerKm) {
        String normalizedPlate = normalizePlate(plate);
        validateRegistration(model, capacity, usageType, odometerKm);

        if (vehicles.existsByPlateIgnoreCase(normalizedPlate)) {
            throw new ConflictException("Já existe um veículo com esta placa");
        }

        Vehicle saved = save(new Vehicle(
                findSector(sectorId),
                normalizedPlate,
                model.trim(),
                capacity,
                usageType.trim(),
                odometerKm
            )
        );

        if (auditLogService != null) {
            auditLogService.recordCurrent(
                    "VEHICLE_CREATED",
                    "VEHICLE",
                    saved.getId().toString(),
                    "Veículo cadastrado: placa " + saved.getPlate() + ", modelo " + saved.getModel()
            );
        }
        return saved;
    }

    @Transactional
    public Vehicle update(UUID id, UUID sectorId, String plate, String model, int capacity, String usageType, long odometerKm) {
        Vehicle vehicle = lock(id);

        if (!vehicle.isActive()) {
            throw new ConflictException("Veículo inativo não pode ser alterado");
        }

        if (odometerKm < vehicle.getCurrentOdometerKm()) {
            throw new ConflictException("A quilometragem não pode ser menor que a atual");
        }

        String normalizedPlate = normalizePlate(plate);
        validateRegistration(model, capacity, usageType, odometerKm);

        if (vehicles.existsByPlateIgnoreCaseAndIdNot(normalizedPlate, id)) {
            throw new ConflictException("Já existe um veículo com esta placa");
        }

        vehicle.update(findSector(sectorId), normalizedPlate, model.trim(), capacity, usageType.trim(), odometerKm);
        save(vehicle);

        if (auditLogService != null) {
            auditLogService.recordCurrent(
                    "VEHICLE_UPDATED",
                    "VEHICLE",
                    vehicle.getId().toString(),
                    "Veículo atualizado: placa " + vehicle.getPlate() + ", modelo " + vehicle.getModel()
            );
        }
        return vehicle;
    }

    @Transactional
    public Vehicle create(br.com.gestaofrota.api.v1.dtos.requests.CreateVehicleRequest r) {
        var vehicle=create(r.sectorId(), r.plate(), r.model(), r.capacity(), r.usageType(), r.currentOdometerKm());
        vehicle.updateDetails(r.year(), r.fuelType(), r.category(), r.notes());
        return vehicle;
    }
    @Transactional
    public Vehicle update(UUID id, br.com.gestaofrota.api.v1.dtos.requests.UpdateVehicleRequest r) {
        var vehicle=update(id, r.sectorId(), r.plate(), r.model(), r.capacity(), r.usageType(), r.currentOdometerKm());
        // Existing clients update the operational fields without sending optional details.
        if (r.year() != null || r.fuelType() != null || r.category() != null || r.notes() != null) {
            vehicle.updateDetails(r.year(), r.fuelType(), r.category(), r.notes());
        }
        return vehicle;
    }

    @Transactional
    public void deactivate(UUID id) {
        Vehicle vehicle = lock(id);
        vehicle.deactivate();
        if (auditLogService != null) {
            auditLogService.recordCurrent(
                    "VEHICLE_DEACTIVATED",
                    "VEHICLE",
                    vehicle.getId().toString(),
                    "Veículo desativado: placa " + vehicle.getPlate()
            );
        }
    }

    private Sector findSector(UUID id) {
        if (id == null) return null;

        return sectors.findById(id).orElseThrow(() -> new ResourceNotFoundException("Setor", id));
    }

    private String normalizePlate(String plate) {
        if (plate == null || !plate.trim().matches("(?i)[a-z0-9]{3}-?[a-z0-9]{4,7}")) {
            throw new InvalidRequestException("Placa deve conter de 7 a 10 letras ou números, com hífen opcional após o terceiro caractere");
        }
        return plate.trim().replace("-", "").toUpperCase(Locale.ROOT);
    }

    private void validateRegistration(String model, int capacity, String usageType, long odometerKm) {
        if (model == null || model.isBlank() || model.trim().length() > 150) {
            throw new InvalidRequestException("Informe o modelo com até 150 caracteres");
        }
        if (usageType == null || usageType.isBlank() || usageType.trim().length() > 50) {
            throw new InvalidRequestException("Informe o tipo de uso com até 50 caracteres");
        }
        if (capacity <= 0) throw new InvalidRequestException("A capacidade deve ser maior que zero");
        if (odometerKm < 0) throw new InvalidRequestException("A quilometragem atual não pode ser negativa");
    }

    private Vehicle lock(UUID id) {
        Vehicle vehicle = vehicles.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Veículo", id));
        // The DTO is built after this transaction. Initialize the optional sector here.
        if (vehicle.getSector() != null) vehicle.getSector().getName();
        return vehicle;
    }

    private Vehicle save(Vehicle vehicle) {
        try {
            return vehicles.saveAndFlush(vehicle);
        } catch (DataIntegrityViolationException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                        && "ux_vehicles_plate_normalized".equals(violation.getConstraintName())) {
                    throw new ConflictException("Já existe um veículo com esta placa");
                }
            }
            throw exception;
        }
    }
}
