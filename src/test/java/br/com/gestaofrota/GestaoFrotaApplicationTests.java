package br.com.gestaofrota;

import br.com.gestaofrota.infra.security.services.CustomUserDetailsService;
import br.com.gestaofrota.infra.security.services.RevokedTokenService;
import br.com.gestaofrota.infra.config.startup.AdminInitializer;
import br.com.gestaofrota.infra.config.startup.AdminProperties;
import br.com.gestaofrota.application.services.SectorService;
import br.com.gestaofrota.application.services.UserService;
import br.com.gestaofrota.application.services.VehicleService;
import br.com.gestaofrota.application.services.VehicleDocumentService;
import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.application.services.DriverDocumentService;
import br.com.gestaofrota.application.services.DriverRegistrationService;
import br.com.gestaofrota.application.services.TripService;
import br.com.gestaofrota.application.services.TripUtilizationService;
import br.com.gestaofrota.application.services.DriverLicenseService;
import br.com.gestaofrota.application.services.MaintenanceService;
import br.com.gestaofrota.application.services.PrimeFuelStationService;
import br.com.gestaofrota.application.services.FuelingService;
import br.com.gestaofrota.application.reports.FuelingReportQueryService;
import br.com.gestaofrota.application.services.TripRequestService;
import br.com.gestaofrota.application.services.NotificationService;
import br.com.gestaofrota.application.services.RouteService;
import br.com.gestaofrota.application.services.TransportService;
import br.com.gestaofrota.application.services.AuditLogService;
import br.com.gestaofrota.application.services.SvoTeamService;
import br.com.gestaofrota.application.services.SvoDutyShiftService;
import br.com.gestaofrota.application.services.FuelCardService;
import br.com.gestaofrota.application.services.SvoDeathRequestService;
import br.com.gestaofrota.application.imports.FleetImportService;
import br.com.gestaofrota.infra.repositories.RolePermissionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@MockitoBean(types = {FuelingReportQueryService.class, br.com.gestaofrota.application.services.DynamicVehicleAssignments.class,
        br.com.gestaofrota.application.reports.ReportSnapshotStore.class,
        br.com.gestaofrota.application.reports.SvoRequestReportService.class})
class GestaoFrotaApplicationTests {
    @MockitoBean
    private br.com.gestaofrota.application.services.SvoCollectionOrderService svoCollectionOrderService;

	@MockitoBean
	private AdminInitializer adminInitializer;

	@MockitoBean
	private CustomUserDetailsService customUserDetailsService;

	@MockitoBean
	private RevokedTokenService revokedTokenService;

	@MockitoBean
	private SectorService sectorService;

	@MockitoBean
	private UserService userService;

	@MockitoBean
	private VehicleService vehicleService;

	@MockitoBean
	private VehicleDocumentService vehicleDocumentService;

	@MockitoBean
	private DriverService driverService;

	@MockitoBean
	private DriverDocumentService driverDocumentService;

	@MockitoBean
	private DriverRegistrationService driverRegistrationService;

	@MockitoBean
	private DriverLicenseService driverLicenseService;

	@MockitoBean
	private TripService tripService;

	@MockitoBean
	private TripUtilizationService tripUtilizationService;

	@MockitoBean
	private MaintenanceService maintenanceService;

	@MockitoBean
	private PrimeFuelStationService primeFuelStationService;

	@MockitoBean
	private FuelingService fuelingService;

	@MockitoBean
	private TripRequestService tripRequestService;

	@MockitoBean
	private NotificationService notificationService;

    @MockitoBean
	private RouteService routeService;

	@MockitoBean
	private TransportService transportService;

	@MockitoBean
	private AuditLogService auditLogService;

	@MockitoBean
	private SvoTeamService svoTeamService;

	@MockitoBean
	private SvoDutyShiftService svoDutyShiftService;

	@MockitoBean
	private FuelCardService fuelCardService;

	@MockitoBean
	private SvoDeathRequestService svoDeathRequestService;

	@MockitoBean
	private FleetImportService fleetImportService;


	@MockitoBean
	private RolePermissionRepository rolePermissionRepository;

	@Autowired
	private AdminProperties adminProperties;

	@Test
	void contextLoadsAndBindsAdminProperties() {
		assertThat(adminProperties.name()).isEqualTo("Administrador de Teste");
		assertThat(adminProperties.email()).isEqualTo("admin.test@exemplo.com");
		assertThat(adminProperties.password()).isEqualTo("senha-de-teste");
		assertThat(adminProperties.sectorName()).isEqualTo("Setor de Teste");
	}

}
