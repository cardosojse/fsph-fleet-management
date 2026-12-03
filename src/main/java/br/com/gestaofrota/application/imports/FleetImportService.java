package br.com.gestaofrota.application.imports;

import br.com.gestaofrota.application.services.DriverService;
import br.com.gestaofrota.application.services.VehicleService;
import br.com.gestaofrota.domain.enums.UserRole;
import br.com.gestaofrota.infra.repositories.DriverRepository;
import br.com.gestaofrota.infra.repositories.SectorRepository;
import br.com.gestaofrota.infra.repositories.UserRepository;
import br.com.gestaofrota.infra.repositories.VehicleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class FleetImportService {
    private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    private final FleetWorkbook workbook;
    private final VehicleRepository vehicles;
    private final DriverRepository drivers;
    private final UserRepository users;
    private final SectorRepository sectors;
    private final VehicleService vehicleService;
    private final DriverService driverService;
    private final JdbcTemplate jdbc;
    private final byte[] tokenKey;

    public FleetImportService(FleetWorkbook workbook, VehicleRepository vehicles, DriverRepository drivers,
                              UserRepository users, SectorRepository sectors, VehicleService vehicleService,
                              DriverService driverService, JdbcTemplate jdbc, @Value("${app.jwt.secret}") String secret) {
        this.workbook = workbook; this.vehicles = vehicles; this.drivers = drivers; this.users = users;
        this.sectors = sectors; this.vehicleService = vehicleService; this.driverService = driverService;
        this.jdbc = jdbc; this.tokenKey = secret.getBytes(StandardCharsets.UTF_8);
    }

    @Transactional(readOnly = true)
    public ImportPreview validate(byte[] file, UUID actorId) {
        return inspect(file, actorId);
    }

    @Transactional(readOnly = true)
    public List<ImportRun> list() {
        return jdbc.query("SELECT id, file_sha256, actor_user_id, imported_at, vehicle_count, driver_count, supplier_count, link_count FROM fleet_import_runs ORDER BY imported_at DESC LIMIT 100",
                (rs, row) -> new ImportRun(rs.getObject("id", UUID.class), rs.getString("file_sha256"),
                        rs.getObject("actor_user_id", UUID.class), rs.getTimestamp("imported_at").toInstant(),
                        rs.getInt("vehicle_count"), rs.getInt("driver_count"), rs.getInt("supplier_count"), rs.getInt("link_count")));
    }

    private ImportPreview inspect(byte[] file, UUID actorId) {
        if (file == null || file.length == 0 || file.length > MAX_FILE_BYTES || !isXlsx(file)) {
            return new ImportPreview(null, false, 0, 0, 0, 0, 1,
                    List.of(FleetWorkbook.issue("Arquivo", 0, "Formato", "", "Arquivo vazio, grande demais ou fora do formato .xlsx", "Envie um .xlsx de até 5 MB.")), Map.of());
        }
        FleetWorkbook.Parsed parsed = workbook.parse(file);
        List<ImportIssue> issues = new ArrayList<>(parsed.issues());
        var rows = parsed.rows();
        Set<String> plates = new HashSet<>();
        Set<String> emails = new HashSet<>();
        Set<String> cnpjs = new HashSet<>();
        for (var row : rows.get("Veículos")) validateVehicle(row, plates, issues);
        for (var row : rows.get("Motoristas")) validateDriver(row, emails, issues);
        for (var row : rows.get("Fornecedores")) {
            String cnpj = row.get("CNPJ (pendente)").replaceAll("\\D", "");
            if (!cnpj.isBlank()) {
                if (!validCnpj(cnpj)) issues.add(FleetWorkbook.issue("Fornecedores", line(row), "CNPJ", row.get("CNPJ (pendente)"), "CNPJ inválido", "Informe um CNPJ válido após confirmação da FSPH."));
                if (!cnpjs.add(cnpj)) issues.add(FleetWorkbook.issue("Fornecedores", line(row), "CNPJ", row.get("CNPJ (pendente)"), "CNPJ repetido no arquivo", "Deixe apenas uma linha por fornecedor."));
            }
            issues.add(FleetWorkbook.issue("Fornecedores", line(row), "Cadastro", "", "Cadastro de locadora pendente de definição", "Confirme razão social, CNPJ e contrato com a FSPH."));
        }
        for (var row : rows.get("Vínculos"))
            issues.add(FleetWorkbook.issue("Vínculos", line(row), "Contrato", "", "Vínculo contratual pendente de definição", "Confirme fornecedor e código oficial do contrato com a FSPH."));
        if (rows.values().stream().allMatch(List::isEmpty))
            issues.add(FleetWorkbook.issue("Arquivo", 0, "Dados", "", "A planilha não contém registros", "Preencha ao menos um veículo ou motorista."));
        String digest = sha256(file);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM fleet_import_runs WHERE file_sha256 = ?)", Boolean.class, digest)))
            issues.add(FleetWorkbook.issue("Arquivo", 0, "Carga", digest, "Arquivo já importado", "Não execute novamente a mesma carga."));
        boolean canImport = issues.stream().noneMatch(i -> "ERRO".equals(i.severity()));
        String token = canImport ? token(digest, actorId, Instant.now().plusSeconds(3600).getEpochSecond()) : null;
        return new ImportPreview(token, canImport, rows.get("Veículos").size(), rows.get("Motoristas").size(),
                rows.get("Fornecedores").size(), rows.get("Vínculos").size(),
                (int) issues.stream().filter(i -> "ERRO".equals(i.severity())).count(), List.copyOf(issues), rows);
    }

    private void validateVehicle(Map<String, String> row, Set<String> plates, List<ImportIssue> issues) {
        int line = line(row);
        String rawPlate = row.get("Placa *");
        String plate = rawPlate.replace("-", "").trim().toUpperCase(Locale.ROOT);
        if (!plate.matches("[A-Z0-9]{7,10}"))
            issues.add(FleetWorkbook.issue("Veículos", line, "Placa", rawPlate, "Placa inválida", "Informe 7 a 10 letras ou números."));
        else {
            if (!plates.add(plate)) issues.add(FleetWorkbook.issue("Veículos", line, "Placa", rawPlate, "Placa repetida no arquivo", "Deixe apenas uma linha por placa."));
            if (vehicles.existsByPlateIgnoreCase(plate)) issues.add(FleetWorkbook.issue("Veículos", line, "Placa", rawPlate, "Veículo já cadastrado", "Remova a linha ou revise a placa."));
        }
        String model = row.get("Modelo *");
        if (model.isBlank() || model.length() > 150) issues.add(FleetWorkbook.issue("Veículos", line, "Modelo", model, "Modelo obrigatório ou longo demais", "Informe um modelo de até 150 caracteres."));
        positiveInteger(row, "Capacidade total de assentos *", "Capacidade", line, issues, false);
        String usage = row.get("Tipo de uso *");
        if (usage.isBlank() || usage.length() > 50) issues.add(FleetWorkbook.issue("Veículos", line, "Tipo de uso", usage, "Tipo de uso obrigatório ou longo demais", "Informe até 50 caracteres."));
        positiveInteger(row, "Hodômetro km *", "Hodômetro", line, issues, true);
        String sector = row.get("Setor");
        if (!sector.isBlank() && sectors.findByNameIgnoreCase(sector).isEmpty())
            issues.add(FleetWorkbook.issue("Veículos", line, "Setor", sector, "Setor inexistente", "Use o nome de um setor já cadastrado."));
    }

    private void validateDriver(Map<String, String> row, Set<String> emails, List<ImportIssue> issues) {
        int line = line(row);
        String raw = row.get("E-mail do usuário *");
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            issues.add(FleetWorkbook.issue("Motoristas", line, "E-mail", raw, "E-mail inválido", "Informe o e-mail de um usuário existente."));
            return;
        }
        if (!emails.add(email)) issues.add(FleetWorkbook.issue("Motoristas", line, "E-mail", raw, "E-mail repetido no arquivo", "Deixe apenas uma linha por usuário."));
        var user = users.findByEmailIgnoreCase(email);
        if (user.isEmpty()) {
            issues.add(FleetWorkbook.issue("Motoristas", line, "E-mail", raw, "Usuário inexistente", "Cadastre antes o usuário com perfil MOTORISTA."));
            return;
        }
        if (!user.get().isActive() || user.get().getRole() != UserRole.MOTORISTA)
            issues.add(FleetWorkbook.issue("Motoristas", line, "E-mail", raw, "Usuário inativo ou sem perfil MOTORISTA", "Corrija o cadastro do usuário."));
        if (drivers.existsByUserId(user.get().getId()))
            issues.add(FleetWorkbook.issue("Motoristas", line, "E-mail", raw, "Motorista já cadastrado", "Remova a linha da carga."));
        String expectedName = row.get("Nome para conferência");
        if (!expectedName.isBlank() && !expectedName.trim().equalsIgnoreCase(user.get().getName()))
            issues.add(new ImportIssue("Motoristas", line, "Nome para conferência", expectedName, "AVISO", "Nome difere do usuário cadastrado", "Confira se o e-mail corresponde à pessoa correta."));
    }

    private static void positiveInteger(Map<String, String> row, String key, String field, int line,
                                        List<ImportIssue> issues, boolean allowZero) {
        String value = row.get(key);
        try {
            long number = Long.parseLong(value);
            if (number < 0 || (!allowZero && number == 0) || (!allowZero && number > Integer.MAX_VALUE)) throw new NumberFormatException();
        } catch (NumberFormatException exception) {
            issues.add(FleetWorkbook.issue("Veículos", line, field, value, "Número inválido", allowZero ? "Informe um inteiro maior ou igual a zero." : "Informe um inteiro positivo."));
        }
    }

    @Transactional
    public ImportOutcome confirm(byte[] file, UUID actorId, String validationToken) {
        String digest = file == null ? "" : sha256(file);
        if (!verifyToken(validationToken, digest, actorId))
            return rejected(actorId, "Arquivo não corresponde a uma validação válida para este administrador.", List.of());
        ImportPreview preview = inspect(file, actorId);
        if (!preview.canImport()) return rejected(actorId, "A carga precisa ser corrigida e validada novamente.", preview.issues());
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("INSERT INTO fleet_import_runs(id,file_sha256,actor_user_id,vehicle_count,driver_count,supplier_count,link_count) VALUES (?,?,?,?,?,0,0) ON CONFLICT (file_sha256) DO NOTHING",
                id, digest, actorId, preview.vehicleCount(), preview.driverCount());
        if (inserted == 0) return rejected(actorId, "Arquivo já importado.", List.of());
        for (var row : preview.rows().get("Veículos")) {
            var sector = row.get("Setor").isBlank() ? null : sectors.findByNameIgnoreCase(row.get("Setor")).orElseThrow().getId();
            vehicleService.create(sector, row.get("Placa *"), row.get("Modelo *"),
                    Integer.parseInt(row.get("Capacidade total de assentos *")), row.get("Tipo de uso *"),
                    Long.parseLong(row.get("Hodômetro km *")));
        }
        for (var row : preview.rows().get("Motoristas")) {
            UUID userId = users.findByEmailIgnoreCase(row.get("E-mail do usuário *").trim()).orElseThrow().getId();
            driverService.create(userId);
        }
        return new ImportOutcome(true, "Carga importada.", id, actorId, Instant.now(),
                preview.vehicleCount(), preview.driverCount(), 0, 0, preview.issues());
    }

    private static ImportOutcome rejected(UUID actorId, String message, List<ImportIssue> issues) {
        return new ImportOutcome(false, message, null, actorId, null, 0, 0, 0, 0, issues);
    }

    private static int line(Map<String, String> row) { return Integer.parseInt(row.get("_linha")); }
    private static boolean validCnpj(String digits) {
        if (!digits.matches("[0-9]{14}") || digits.chars().distinct().count() == 1) return false;
        for (int size = 12; size <= 13; size++) {
            int weight = size == 12 ? 5 : 6;
            int sum = 0;
            for (int i = 0; i < size; i++) {
                sum += Character.digit(digits.charAt(i), 10) * weight;
                weight = weight == 2 ? 9 : weight - 1;
            }
            int check = sum % 11 < 2 ? 0 : 11 - sum % 11;
            if (check != Character.digit(digits.charAt(size), 10)) return false;
        }
        return true;
    }
    private static boolean isXlsx(byte[] file) { return file.length > 4 && file[0] == 'P' && file[1] == 'K'; }
    private static String sha256(byte[] file) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file)); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }
    private String token(String digest, UUID actor, long expires) {
        String body = digest + ":" + actor + ":" + expires;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(body.getBytes(StandardCharsets.UTF_8)) + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(body));
    }
    private boolean verifyToken(String token, String digest, UUID actor) {
        if (token == null) return false;
        try {
            String[] parts = token.split("\\.", -1);
            if (parts.length != 2) return false;
            String body = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(sign(body), Base64.getUrlDecoder().decode(parts[1]))) return false;
            String[] fields = body.split(":", -1);
            return fields.length == 3 && fields[0].equals(digest) && fields[1].equals(actor.toString()) && Long.parseLong(fields[2]) > Instant.now().getEpochSecond();
        } catch (RuntimeException exception) { return false; }
    }
    private byte[] sign(String body) {
        try { Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(tokenKey, "HmacSHA256")); return mac.doFinal(body.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception exception) { throw new IllegalStateException(exception); }
    }
}
