package com.ninedots.asset_track_api.dto;

import com.ninedots.asset_track_api.model.Audit;

import java.time.Instant;
import java.util.UUID;

public record AuditResponse(
        UUID auditId,
        String assetId,
        String assetName,
        UUID inspectorId,
        String inspectorUsername,
        String conditionStatus,
        String notes,
        String gpsCoords,
        Instant clientTimestamp,
        Instant serverReceivedAt,
        String photoUrl,
        boolean idempotentReplay
) {
    public static AuditResponse from(Audit audit, boolean idempotentReplay) {
        return new AuditResponse(
                audit.getAuditId(),
                audit.getAsset().getId(),
                audit.getAsset().getName(),
                audit.getInspector().getId(),
                audit.getInspector().getUsername(),
                audit.getConditionStatus(),
                audit.getNotes(),
                audit.getGpsCoords(),
                audit.getClientTimestamp(),
                audit.getServerReceivedAt(),
                "/audits/" + audit.getAuditId() + "/photo",
                idempotentReplay
        );
    }
}
