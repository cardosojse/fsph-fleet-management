package br.com.gestaofrota.application.imports;

import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.application.services.VehicleService;
import br.com.gestaofrota.infra.repositories.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FleetImportServiceTests {
    private FleetWorkbook workbook;
    private VehicleRepository vehicles;
    private JdbcTemplate jdbc;
    private VehicleService vehicleService;
    private FleetImportService service;
    private final UUID actor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        workbook = new FleetWorkbook();
        vehicles = mock(VehicleRepository.class);
        jdbc = mock(JdbcTemplate.class);
        vehicleService = mock(VehicleService.class);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), anyString())).thenReturn(false);
        service = new FleetImportService(workbook, vehicles, mock(DriverRepository.class),
                mock(UserRepository.class), mock(SectorRepository.class), vehicleService,
                mock(DriverService.class), jdbc, "segredo-de-teste-com-mais-de-32-caracteres");
    }

    @Test
    void formulasAndUnexpectedDataColumnsCannotBeSilentlyImported() throws Exception {
        byte[] file = editWorkbook(w -> {
            var row = w.getSheet("Veículos").createRow(1);
            row.createCell(0).setCellValue("NVL0615"); row.createCell(1).setCellValue("Fiat Ducato");
            row.createCell(2).setCellFormula("1+2"); row.createCell(3).setCellValue("CARGA");
            row.createCell(4).setCellValue(0); row.createCell(8).setCellValue("Dado que seria descartado");
            w.getSheet("Motoristas").createRow(1).createCell(4).setCellValue("Nome sem coluna de e-mail");
        });
        var preview = service.validate(file, actor);
        assertFalse(preview.canImport());
        assertTrue(preview.issues().stream().anyMatch(i -> i.error().contains("Fórmulas")));
        assertEquals(2, preview.issues().stream().filter(i -> i.error().equals("Dado em coluna não prevista")).count());
        verifyNoInteractions(vehicleService);
    }

    @Test
    void excessiveRowsAndCorruptExcelProduceBlockingIssues() throws Exception {
        byte[] tooMany = editWorkbook(w -> w.getSheet("Veículos").createRow(FleetWorkbook.MAX_ROWS_PER_SHEET + 1).createCell(0).setCellValue("NVL0615"));
        assertTrue(service.validate(tooMany, actor).issues().stream().anyMatch(i -> i.error().equals("Limite de linhas excedido")));
        assertFalse(service.validate(new byte[] {'P', 'K', 0, 0, 0}, actor).canImport());
        assertFalse(service.validate(new byte[5 * 1024 * 1024 + 1], actor).canImport());
        verifyNoInteractions(vehicleService);
    }

    @Test
    void tamperedTokenAndChangedDatabaseBlockConfirmation() throws Exception {
        byte[] file = validVehicle();
        var preview = service.validate(file, actor);
        assertFalse(service.confirm(file, actor, preview.validationToken() + "x").imported());
        when(vehicles.existsByPlateIgnoreCase("NVL0615")).thenReturn(true);
        assertFalse(service.confirm(file, actor, preview.validationToken()).imported());
        verifyNoInteractions(vehicleService);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void emptyWorkbookIsRejectedWithoutWrites() {
        ImportPreview result = service.validate(workbook.template(), actor);
        assertFalse(result.canImport());
        assertTrue(result.issues().stream().anyMatch(i -> i.error().contains("não contém registros")));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(vehicleService);
    }

    @Test
    void missingSheetAndInvalidPlateAreReportedWithOriginalLocation() throws Exception {
        byte[] file = editWorkbook(w -> {
            w.removeSheetAt(w.getSheetIndex("Fornecedores"));
            var row = w.getSheet("Veículos").createRow(1);
            row.createCell(0).setCellValue("PLACA?"); row.createCell(1).setCellValue("Modelo");
            row.createCell(2).setCellValue(5); row.createCell(3).setCellValue("ADMINISTRATIVO");
            row.createCell(4).setCellValue(0);
        });
        ImportPreview result = service.validate(file, actor);
        assertFalse(result.canImport());
        assertTrue(result.issues().stream().anyMatch(i -> i.sheet().equals("Fornecedores") && i.error().contains("Aba obrigatória")));
        assertTrue(result.issues().stream().anyMatch(i -> i.sheet().equals("Veículos") && i.row() == 2 && i.field().equals("Placa")));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void duplicatePlatesAreRejectedBeforeConfirmation() throws Exception {
        byte[] file = editWorkbook(w -> {
            for (int i = 1; i <= 2; i++) {
                var row = w.getSheet("Veículos").createRow(i);
                row.createCell(0).setCellValue(i == 1 ? "NVL-0615" : "NVL0615");
                row.createCell(1).setCellValue("Fiat Ducato"); row.createCell(2).setCellValue(3);
                row.createCell(3).setCellValue("CARGA"); row.createCell(4).setCellValue(0);
            }
        });
        ImportPreview result = service.validate(file, actor);
        assertFalse(result.canImport());
        assertTrue(result.issues().stream().anyMatch(i -> i.error().contains("repetida no arquivo")));
    }

    @Test
    void existingPlateAndUnknownSectorAreBothReported() throws Exception {
        when(vehicles.existsByPlateIgnoreCase("NVL0615")).thenReturn(true);
        byte[] file = editWorkbook(w -> {
            var row = w.getSheet("Veículos").createRow(1);
            row.createCell(0).setCellValue("NVL0615"); row.createCell(1).setCellValue("Fiat Ducato");
            row.createCell(2).setCellValue(3); row.createCell(3).setCellValue("CARGA");
            row.createCell(4).setCellValue(0); row.createCell(5).setCellValue("Setor inexistente");
        });
        ImportPreview result = service.validate(file, actor);
        assertFalse(result.canImport());
        assertTrue(result.issues().stream().anyMatch(i -> i.error().equals("Veículo já cadastrado")));
        assertTrue(result.issues().stream().anyMatch(i -> i.error().equals("Setor inexistente")));
    }

    @Test
    void unknownDriverUserAndPendingSupplierProduceBlockingIssues() throws Exception {
        byte[] file = editWorkbook(w -> {
            w.getSheet("Motoristas").createRow(1).createCell(0).setCellValue("motorista@exemplo.com");
            var supplier = w.getSheet("Fornecedores").createRow(1);
            supplier.createCell(0).setCellValue("123");
            supplier.createCell(1).setCellValue("Locadora a confirmar");
        });
        ImportPreview result = service.validate(file, actor);
        assertFalse(result.canImport());
        assertTrue(result.issues().stream().anyMatch(i -> i.error().equals("Usuário inexistente")));
        assertTrue(result.issues().stream().anyMatch(i -> i.error().equals("CNPJ inválido")));
        assertTrue(result.issues().stream().anyMatch(i -> i.error().contains("pendente de definição")));
        try (XSSFWorkbook report = new XSSFWorkbook(new ByteArrayInputStream(workbook.report(result.issues())))) {
            assertEquals("Inconsistências", report.getSheetAt(0).getSheetName());
            assertTrue(report.getSheetAt(0).getLastRowNum() >= 3);
        }
    }

    @Test
    void onlyValidatedIdenticalFileCanBeConfirmed() throws Exception {
        byte[] file = validVehicle();
        ImportPreview preview = service.validate(file, actor);
        assertTrue(preview.canImport());
        assertNotNull(preview.validationToken());
        assertFalse(service.confirm(file, UUID.randomUUID(), preview.validationToken()).imported());
        assertFalse(service.confirm(validVehicleWithOtherPlate(), actor, preview.validationToken()).imported());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void validFileCreatesVehicleAndImportRecord() throws Exception {
        byte[] file = validVehicle();
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        ImportOutcome result = service.confirm(file, actor, service.validate(file, actor).validationToken());
        assertTrue(result.imported());
        assertEquals(1, result.vehicleCount());
        verify(vehicleService).create(null, "NVL0615", "Fiat Ducato", 3, "CARGA", 0L);
    }

    private byte[] validVehicle() throws Exception { return vehicle("NVL0615"); }
    private byte[] validVehicleWithOtherPlate() throws Exception { return vehicle("RRA3D37"); }
    private byte[] vehicle(String plate) throws Exception {
        return editWorkbook(w -> {
            var row = w.getSheet("Veículos").createRow(1);
            row.createCell(0).setCellValue(plate); row.createCell(1).setCellValue("Fiat Ducato");
            row.createCell(2).setCellValue(3); row.createCell(3).setCellValue("CARGA");
            row.createCell(4).setCellValue(0);
        });
    }
    private byte[] editWorkbook(java.util.function.Consumer<XSSFWorkbook> edit) throws Exception {
        try (XSSFWorkbook w = new XSSFWorkbook(new ByteArrayInputStream(workbook.template()));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            edit.accept(w); w.write(out); return out.toByteArray();
        }
    }
}
