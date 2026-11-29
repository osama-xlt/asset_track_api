package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.dto.AuditResponse;
import com.ninedots.asset_track_api.dto.PagedResponse;
import com.ninedots.asset_track_api.exception.ApiException;
import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.Audit;
import com.ninedots.asset_track_api.model.User;
import com.ninedots.asset_track_api.repository.AssetRepository;
import com.ninedots.asset_track_api.repository.AuditRepository;
import com.ninedots.asset_track_api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditService {

    private final AuditRepository auditRepository;
    private final AssetRepository assetRepository;
    private final UserRepository userRepository;
    private final PhotoStorageService photoStorageService;
    private final PlatformTransactionManager transactionManager;

    public record AuditSubmissionResult(AuditResponse response, boolean created) {
    }

    public record PhotoDownload(Resource resource, String contentType, String filename) {
    }

    public AuditSubmissionResult submitAudit(
            String auditIdRaw,
            String assetIdRaw,
            String conditionStatusRaw,
            String notes,
            String gpsCoordsRaw,
            String clientTimestampRaw,
            MultipartFile photo,
            UUID authenticatedUserId
    ) {
        UUID auditId = parseUuid(auditIdRaw, "auditId");

        // Fast idempotency check: if auditId already exists, return clean success without duplicating record or file
        Optional<Audit> existing = readAuditById(auditId);
        if (existing.isPresent()) {
            log.info("Idempotent replay detected for auditId={}", auditId);
            return new AuditSubmissionResult(AuditResponse.from(existing.get(), true), false);
        }

        String assetId = requireNonBlank(assetIdRaw, "assetId");
        String conditionStatus = requireNonBlank(conditionStatusRaw, "conditionStatus").toUpperCase(Locale.ROOT);
        String gpsCoords = validateGpsCoords(gpsCoordsRaw);
        Instant clientTimestamp = AssetService.parseIsoUtcTimestamp(
                requireNonBlank(clientTimestampRaw, "clientTimestamp"),
                "clientTimestamp"
        );

        Asset asset = assetRepository.findById(assetId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Asset not found: " + assetId));

        User inspector = userRepository.findById(authenticatedUserId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Authenticated inspector not found"));

        PhotoStorageService.StoredPhoto storedPhoto = photoStorageService.storeAuditPhoto(auditId, photo);

        TransactionTemplate writeTx = new TransactionTemplate(transactionManager);
        writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        try {
            Audit saved = writeTx.execute(status -> {
                Optional<Audit> alreadySaved = auditRepository.findWithDetailsByAuditId(auditId);
                if (alreadySaved.isPresent()) {
                    return null;
                }
                Audit audit = Audit.builder()
                        .auditId(auditId)
                        .asset(asset)
                        .inspector(inspector)
                        .conditionStatus(conditionStatus)
                        .notes(notes == null ? null : notes.trim())
                        .gpsCoords(gpsCoords)
                        .clientTimestamp(clientTimestamp)
                        .serverReceivedAt(Instant.now())
                        .photoFilename(storedPhoto.filename())
                        .photoContentType(storedPhoto.contentType())
                        .photoSizeBytes(storedPhoto.sizeBytes())
                        .build();
                auditRepository.saveAndFlush(audit);
                return auditRepository.findWithDetailsByAuditId(auditId).orElse(audit);
            });

            if (saved == null) {
                Audit concurrentWinner = readAuditById(auditId)
                        .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Audit lookup failed after idempotent check"));
                return new AuditSubmissionResult(AuditResponse.from(concurrentWinner, true), false);
            }

            return new AuditSubmissionResult(AuditResponse.from(saved, false), true);
        } catch (DataIntegrityViolationException duplicateKeyEx) {
            log.info("Concurrent duplicate auditId={} caught via database constraint; returning existing record", auditId);
            Audit concurrentWinner = readAuditById(auditId)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Duplicate audit submission conflict"));
            return new AuditSubmissionResult(AuditResponse.from(concurrentWinner, true), false);
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<AuditResponse> getAudits(
            String assetId,
            UUID userId,
            String username,
            boolean mine,
            UUID authenticatedUserId,
            int page,
            int size,
            String sortDir
    ) {
        if (page < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "page must be >= 0");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "size must be between 1 and 100");
        }

        UUID effectiveUserId = userId;
        if (mine) {
            effectiveUserId = authenticatedUserId;
        } else if (effectiveUserId == null && username != null && !username.isBlank()) {
            effectiveUserId = userRepository.findByIdentifier(username)
                    .map(User::getId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found: " + username));
        }

        Specification<Audit> spec = (root, query, cb) -> cb.conjunction();
        if (assetId != null && !assetId.isBlank()) {
            String trimmedAssetId = assetId.trim();
            spec = spec.and((root, query, cb) -> cb.equal(root.get("asset").get("id"), trimmedAssetId));
        }
        if (effectiveUserId != null) {
            UUID targetUserId = effectiveUserId;
            spec = spec.and((root, query, cb) -> cb.equal(root.get("inspector").get("id"), targetUserId));
        }

        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(page, size, Sort.by(direction, "clientTimestamp"));

        Page<Audit> resultPage = auditRepository.findAll(spec, pageable);
        return PagedResponse.from(resultPage.map(audit -> AuditResponse.from(audit, false)));
    }

    @Transactional(readOnly = true)
    public PhotoDownload getAuditPhoto(UUID auditId) {
        Audit audit = auditRepository.findById(auditId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Audit not found: " + auditId));
        Resource resource = photoStorageService.loadPhotoAsResource(audit.getPhotoFilename());
        String contentType = audit.getPhotoContentType() != null ? audit.getPhotoContentType() : "image/jpeg";
        return new PhotoDownload(resource, contentType, audit.getPhotoFilename());
    }

    private Optional<Audit> readAuditById(UUID auditId) {
        TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        return readTx.execute(status -> auditRepository.findWithDetailsByAuditId(auditId));
    }

    private static UUID parseUuid(String raw, String fieldName) {
        String nonBlank = requireNonBlank(raw, fieldName);
        try {
            return UUID.fromString(nonBlank);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be a valid UUID");
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " is required");
        }
        return value.trim();
    }

    private static String validateGpsCoords(String gpsCoordsRaw) {
        String value = requireNonBlank(gpsCoordsRaw, "gpsCoords");
        String[] parts = value.split(",");
        if (parts.length == 2) {
            try {
                double lat = Double.parseDouble(parts[0].trim());
                double lng = Double.parseDouble(parts[1].trim());
                if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "gpsCoords latitude must be [-90, 90] and longitude [-180, 180]");
                }
                return lat + "," + lng;
            } catch (NumberFormatException ex) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "gpsCoords must be formatted as 'latitude,longitude' (e.g. '37.7749,-122.4194')");
            }
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "gpsCoords must be formatted as 'latitude,longitude' (e.g. '37.7749,-122.4194')");
    }
}
