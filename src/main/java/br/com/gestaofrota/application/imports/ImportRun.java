package br.com.gestaofrota.application.imports;

import java.time.Instant;
import java.util.UUID;

public record ImportRun(UUID id, String fileSha256, UUID actorUserId, Instant importedAt,
                        int vehicleCount, int driverCount, int supplierCount, int linkCount) { }
