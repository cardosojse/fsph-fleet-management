package br.com.gestaofrota.application.imports;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ImportOutcome(boolean imported, String message, UUID importId, UUID actorUserId,
                            Instant importedAt, int vehicleCount, int driverCount,
                            int supplierCount, int linkCount, List<ImportIssue> issues) {
}
