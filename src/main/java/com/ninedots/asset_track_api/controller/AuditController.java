package com.ninedots.asset_track_api.controller;

import com.ninedots.asset_track_api.dto.AuditResponse;
import com.ninedots.asset_track_api.dto.PagedResponse;
import com.ninedots.asset_track_api.service.AssetService;
import com.ninedots.asset_track_api.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/audits")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;
    private final AssetService assetService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AuditResponse> submitAudit(
            @RequestParam("auditId") String auditId,
            @RequestParam("assetId") String assetId,
            @RequestParam("conditionStatus") String conditionStatus,
            @RequestParam(value = "notes", required = false) String notes,
            @RequestParam("gpsCoords") String gpsCoords,
            @RequestParam("clientTimestamp") String clientTimestamp,
            @RequestPart("photo") MultipartFile photo,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authenticatedUserId = UUID.fromString(jwt.getSubject());
        AuditService.AuditSubmissionResult result = auditService.submitAudit(
                auditId,
                assetId,
                conditionStatus,
                notes,
                gpsCoords,
                clientTimestamp,
                photo,
                authenticatedUserId
        );

        if (result.created()) {
            assetService.updateAssetFromAudit(
                    result.response().assetId(),
                    result.response().conditionStatus(),
                    result.response().serverReceivedAt()
            );
            return ResponseEntity
                    .created(URI.create("/audits/" + result.response().auditId()))
                    .body(result.response());
        }
        return ResponseEntity.status(HttpStatus.OK).body(result.response());
    }

    @GetMapping
    public ResponseEntity<PagedResponse<AuditResponse>> getAudits(
            @RequestParam(required = false) String assetId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) String username,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "desc") String sortDir,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID authenticatedUserId = UUID.fromString(jwt.getSubject());
        return ResponseEntity.ok(auditService.getAudits(
                assetId,
                userId,
                username,
                mine,
                authenticatedUserId,
                page,
                size,
                sortDir
        ));
    }

    @GetMapping("/{auditId}/photo")
    public ResponseEntity<Resource> getAuditPhoto(@PathVariable UUID auditId) {
        AuditService.PhotoDownload download = auditService.getAuditPhoto(auditId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + download.filename() + "\"")
                .body(download.resource());
    }
}
