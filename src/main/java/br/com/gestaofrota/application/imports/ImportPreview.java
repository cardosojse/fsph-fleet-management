package br.com.gestaofrota.application.imports;

import java.util.List;
import java.util.Map;

public record ImportPreview(String validationToken, boolean canImport, int vehicleCount,
                            int driverCount, int supplierCount, int linkCount,
                            int errorCount, List<ImportIssue> issues,
                            Map<String, List<Map<String, String>>> rows) {
}
