package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.dto.AssetResponse;
import com.ninedots.asset_track_api.dto.PagedResponse;
import com.ninedots.asset_track_api.exception.ApiException;
import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AssetService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "name", "serialTag", "status", "lastUpdatedAt");

    private final AssetRepository assetRepository;

    @Transactional(readOnly = true)
    public PagedResponse<AssetResponse> getAssets(
            UUID assignedUserId,
            int page,
            int size,
            String sortBy,
            String sortDir,
            String updatedSinceRaw
    ) {
        if (page < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "page must be >= 0");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "size must be between 1 and 100");
        }
        if (!ALLOWED_SORT_FIELDS.contains(sortBy)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported sortBy field: " + sortBy);
        }

        Sort.Direction direction = "desc".equalsIgnoreCase(sortDir) ? Sort.Direction.DESC : Sort.Direction.ASC;
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortBy));

        Page<Asset> assetsPage;
        if (updatedSinceRaw != null && !updatedSinceRaw.isBlank()) {
            Instant updatedSince = parseIsoUtcTimestamp(updatedSinceRaw.trim(), "updatedSince");
            assetsPage = assetRepository.findByAssignedToUser_IdAndLastUpdatedAtAfter(assignedUserId, updatedSince, pageable);
        } else {
            assetsPage = assetRepository.findByAssignedToUser_Id(assignedUserId, pageable);
        }

        return PagedResponse.from(assetsPage.map(AssetResponse::from));
    }

    @Transactional
    public AssetResponse updateAssetFromAudit(String assetId, String conditionStatus, Instant updatedAt) {
        Asset asset = assetRepository.findById(assetId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Asset not found: " + assetId));

        AssetStatus newStatus = resolveAssetStatus(conditionStatus, asset.getStatus());
        Instant effectiveTimestamp = updatedAt != null ? updatedAt : Instant.now();

        asset.setStatus(newStatus);
        asset.setLastUpdatedAt(effectiveTimestamp);
        Asset saved = assetRepository.save(asset);
        return AssetResponse.from(saved);
    }

    public static AssetStatus resolveAssetStatus(String conditionStatus, AssetStatus fallbackStatus) {
        if (conditionStatus == null || conditionStatus.isBlank()) {
            return fallbackStatus;
        }
        String normalized = conditionStatus.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[\\s-]+", "_");

        return switch (normalized) {
            case "ACTIVE", "GOOD", "EXCELLENT", "FAIR", "OK", "OPERATIONAL", "NORMAL", "WORKING", "PASS", "PASSED", "HEALTHY" ->
                    AssetStatus.ACTIVE;
            case "MAINTENANCE", "NEEDS_MAINTENANCE", "MAINTENANCE_REQUIRED", "UNDER_MAINTENANCE",
                 "NEEDS_REPAIR", "REPAIR", "REPAIR_REQUIRED", "POOR", "BAD", "CRITICAL",
                 "DAMAGED", "FAULTY", "BROKEN", "DEFECTIVE", "FAIL", "FAILED", "WARNING" ->
                    AssetStatus.MAINTENANCE;
            case "RETIRED", "DECOMMISSIONED", "SCRAPPED", "DISPOSED", "OUT_OF_SERVICE", "INACTIVE", "OBSOLETE" ->
                    AssetStatus.RETIRED;
            default -> {
                if (normalized.contains("RETIRE") || normalized.contains("DECOMMISSION") || normalized.contains("SCRAP")) {
                    yield AssetStatus.RETIRED;
                }
                if (normalized.contains("MAINTENANCE") || normalized.contains("REPAIR")
                        || normalized.contains("DAMAGE") || normalized.contains("CRITICAL")
                        || normalized.contains("POOR") || normalized.contains("FAULT")) {
                    yield AssetStatus.MAINTENANCE;
                }
                yield fallbackStatus;
            }
        };
    }

    public static Instant parseIsoUtcTimestamp(String value, String paramName) {
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }
        try {
            String offsetNormalized = trimmed.contains("T") ? trimmed.replace(' ', '+') : trimmed;
            return OffsetDateTime.parse(offsetNormalized).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            String localNormalized = trimmed.contains("T") ? trimmed : trimmed.replaceFirst(" ", "T");
            return LocalDateTime.parse(localNormalized).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ex) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid " + paramName + " timestamp '" + value + "'; expected ISO-8601 UTC format (e.g. 2026-11-24T11:20:00Z or 2026-11-30T00:37:09.000)"
            );
        }
    }
}
