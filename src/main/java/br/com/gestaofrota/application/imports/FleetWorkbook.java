package br.com.gestaofrota.application.imports;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

@Component
public class FleetWorkbook {
    public static final int MAX_ROWS_PER_SHEET = 2000;
    public static final Map<String, List<String>> HEADERS = Map.of(
            "Veículos", List.of("Placa *", "Modelo *", "Capacidade total de assentos *", "Tipo de uso *", "Hodômetro km *", "Setor"),
            "Motoristas", List.of("E-mail do usuário *", "Nome para conferência"),
            "Fornecedores", List.of("CNPJ (pendente)", "Razão social (pendente)"),
            "Vínculos", List.of("Placa (pendente)", "CNPJ do fornecedor (pendente)", "Código oficial do contrato (pendente)")
    );
    public static final List<String> SHEETS = List.of("Veículos", "Motoristas", "Fornecedores", "Vínculos");

    public Parsed parse(byte[] file) {
        List<ImportIssue> issues = new ArrayList<>();
        Map<String, List<Map<String, String>>> rows = new LinkedHashMap<>();
        for (String name : SHEETS) rows.put(name, new ArrayList<>());
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            DataFormatter formatter = new DataFormatter(Locale.forLanguageTag("pt-BR"));
            for (String name : SHEETS) {
                Sheet sheet = workbook.getSheet(name);
                if (sheet == null) {
                    issues.add(issue(name, 0, "Aba", "", "Aba obrigatória ausente", "Use a planilha modelo."));
                    continue;
                }
                List<String> expected = HEADERS.get(name);
                Row header = sheet.getRow(0);
                boolean validHeader = true;
                for (int col = 0; col < expected.size(); col++) {
                    String actual = cell(header, col, formatter);
                    if (!expected.get(col).equals(actual)) {
                        issues.add(issue(name, 1, expected.get(col), actual, "Cabeçalho ausente ou alterado", "Baixe o modelo atualizado e mantenha os cabeçalhos."));
                        validHeader = false;
                    }
                }
                if (header != null) for (int col = expected.size(); col < header.getLastCellNum(); col++) {
                    String extra = cell(header, col, formatter);
                    if (!extra.isBlank()) {
                        issues.add(issue(name, 1, "Coluna adicional", extra, "Cabeçalho inesperado", "Use apenas as colunas do modelo."));
                        validHeader = false;
                    }
                }
                if (!validHeader) continue;
                if (sheet.getLastRowNum() > MAX_ROWS_PER_SHEET) {
                    issues.add(issue(name, MAX_ROWS_PER_SHEET + 2, "Linhas", "", "Limite de linhas excedido", "Envie no máximo " + MAX_ROWS_PER_SHEET + " registros por aba."));
                    continue;
                }
                int lastDataRow = 0;
                for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                    if (hasValues(sheet.getRow(i), expected.size(), formatter)) lastDataRow = i;
                }
                for (int i = 1; i <= lastDataRow; i++) {
                    Row row = sheet.getRow(i);
                    if (!hasValues(row, expected.size(), formatter)) {
                        issues.add(issue(name, i + 1, "Linha", "", "Linha vazia entre registros", "Remova a linha vazia."));
                        continue;
                    }
                    Map<String, String> values = new LinkedHashMap<>();
                    for (Cell source : row) {
                        if (source.getColumnIndex() >= expected.size() && !formatter.formatCellValue(source).isBlank()) {
                            issues.add(issue(name, i + 1, "Coluna adicional", formatter.formatCellValue(source), "Dado em coluna não prevista", "Use apenas as colunas do modelo; nenhum dado adicional será importado."));
                        }
                    }
                    for (int col = 0; col < expected.size(); col++) {
                        Cell source = row == null ? null : row.getCell(col);
                        if (source != null && source.getCellType() == CellType.FORMULA) {
                            issues.add(issue(name, i + 1, expected.get(col), "fórmula", "Fórmulas não são aceitas", "Cole o valor final como texto ou número."));
                        }
                        values.put(expected.get(col), cell(row, col, formatter));
                    }
                    values.put("_linha", Integer.toString(i + 1));
                    rows.get(name).add(values);
                }
            }
        } catch (Exception exception) {
            issues.add(issue("Arquivo", 0, "Formato", "", "Arquivo Excel inválido ou corrompido", "Envie um arquivo .xlsx gerado a partir do modelo."));
        }
        return new Parsed(rows, issues);
    }

    public byte[] template() {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet instructions = workbook.createSheet("Instruções");
            String[] lines = {
                    "Importação inicial da frota", "Preencha as quatro abas sem alterar os cabeçalhos.",
                    "* indica campo obrigatório. Não inclua senhas nesta planilha.",
                    "Motoristas: informe o e-mail de um usuário ativo com perfil MOTORISTA já cadastrado.",
                    "Capacidade total de assentos inclui o motorista. No Anexo A, vagas disponíveis excluem o motorista.",
                    "Fornecedores e vínculos: aguardam CNPJ, razão social e código oficial dos contratos confirmados pela FSPH.",
                    "Até essa confirmação, deixe essas duas abas sem dados. Linhas preenchidas nelas impedem a importação.",
                    "As S10 do SVO precisam de placa, capacidade de assentos e hodômetro. A capacidade de quatro óbitos não é de assentos.",
                    "O nome do motorista no Anexo A é situação atual; esta importação não cria vínculo permanente motorista-veículo."
            };
            for (int i = 0; i < lines.length; i++) instructions.createRow(i).createCell(0).setCellValue(lines[i]);
            instructions.setColumnWidth(0, 11000);
            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont(); font.setBold(true); font.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(font); headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            for (String name : SHEETS) {
                Sheet sheet = workbook.createSheet(name);
                Row row = sheet.createRow(0);
                List<String> headers = HEADERS.get(name);
                for (int i = 0; i < headers.size(); i++) {
                    Cell cell = row.createCell(i); cell.setCellValue(headers.get(i)); cell.setCellStyle(headerStyle);
                    sheet.setColumnWidth(i, Math.min(10500, Math.max(4500, headers.get(i).length() * 300)));
                }
                sheet.createFreezePane(0, 1);
                sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, headers.size() - 1));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(); workbook.write(out); return out.toByteArray();
        } catch (IOException exception) { throw new IllegalStateException("Falha ao gerar modelo", exception); }
    }

    public byte[] report(List<ImportIssue> issues) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Inconsistências");
            String[] headers = {"Aba", "Linha", "Campo", "Valor informado", "Tipo", "Erro", "Orientação de correção"};
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) header.createCell(i).setCellValue(headers[i]);
            CellStyle errorStyle = workbook.createCellStyle(); errorStyle.setFillForegroundColor(IndexedColors.ROSE.getIndex()); errorStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle warningStyle = workbook.createCellStyle(); warningStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex()); warningStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            int index = 1;
            for (ImportIssue issue : issues) {
                Row row = sheet.createRow(index++);
                String[] values = {issue.sheet(), Integer.toString(issue.row()), issue.field(), issue.value(), issue.severity(), issue.error(), issue.correction()};
                for (int i = 0; i < values.length; i++) { Cell cell = row.createCell(i); cell.setCellValue(values[i]); cell.setCellStyle("ERRO".equals(issue.severity()) ? errorStyle : warningStyle); }
            }
            for (int i = 0; i < headers.length; i++) sheet.setColumnWidth(i, i >= 5 ? 11000 : 6000);
            sheet.createFreezePane(0, 1);
            ByteArrayOutputStream out = new ByteArrayOutputStream(); workbook.write(out); return out.toByteArray();
        } catch (IOException exception) { throw new IllegalStateException("Falha ao gerar relatório", exception); }
    }

    private static boolean hasValues(Row row, int count, DataFormatter formatter) {
        if (row == null) return false;
        for (Cell source : row) if (!formatter.formatCellValue(source).isBlank()) return true;
        return false;
    }

    private static String cell(Row row, int col, DataFormatter formatter) {
        if (row == null || row.getCell(col) == null) return "";
        return formatter.formatCellValue(row.getCell(col)).trim();
    }

    public static ImportIssue issue(String sheet, int row, String field, String value, String error, String correction) {
        return new ImportIssue(sheet, row, field, value, "ERRO", error, correction);
    }

    public record Parsed(Map<String, List<Map<String, String>>> rows, List<ImportIssue> issues) { }
}
