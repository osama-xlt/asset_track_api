package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.model.Audit;
import com.ninedots.asset_track_api.model.User;
import com.ninedots.asset_track_api.repository.AssetRepository;
import com.ninedots.asset_track_api.repository.AuditRepository;
import com.ninedots.asset_track_api.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceUnitTest {

    @Mock
    private AuditRepository auditRepository;

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PhotoStorageService photoStorageService;

    private AuditService auditService;

    private User inspector;
    private Asset asset;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager noOpTxManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
            }
        };

        this.auditService = new AuditService(
                auditRepository,
                assetRepository,
                userRepository,
                photoStorageService,
                noOpTxManager
        );

        this.inspector = User.builder()
                .id(UUID.fromString("11111111-1111-1111-1111-111111111111"))
                .username("inspector1")
                .email("inspector@assettrack.com")
                .passwordHash("hashed")
                .fullName("Alex Rivera")
                .role("INSPECTOR")
                .createdAt(Instant.parse("2026-11-01T00:00:00Z"))
                .build();

        this.asset = new Asset(
                "AST-1001",
                "Industrial Air Compressor A1",
                "TAG-8841-WH1",
                AssetStatus.ACTIVE,
                Instant.parse("2026-11-20T08:15:00Z"),
                inspector
        );
    }

    @Test
    void submitAudit_whenAuditIdAlreadyExists_returnsIdempotentReplayWithoutSavingDuplicateOrPhoto() {
        UUID existingAuditId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        Audit existingAudit = Audit.builder()
                .auditId(existingAuditId)
                .asset(asset)
                .inspector(inspector)
                .conditionStatus("GOOD")
                .notes("Initial offline submission")
                .gpsCoords("37.7749,-122.4194")
                .clientTimestamp(Instant.parse("2026-11-29T10:00:00Z"))
                .serverReceivedAt(Instant.parse("2026-11-29T10:05:00Z"))
                .photoFilename(existingAuditId + ".jpg")
                .photoContentType("image/jpeg")
                .photoSizeBytes(128L)
                .build();

        when(auditRepository.findWithDetailsByAuditId(existingAuditId))
                .thenReturn(Optional.of(existingAudit));

        MockMultipartFile retryPhoto = new MockMultipartFile(
                "photo", "retry.jpg", "image/jpeg", "img".getBytes(StandardCharsets.UTF_8)
        );

        AuditService.AuditSubmissionResult result = auditService.submitAudit(
                existingAuditId.toString(),
                "AST-1001",
                "GOOD",
                "Initial offline submission",
                "37.7749,-122.4194",
                "2026-11-29T10:00:00Z",
                retryPhoto,
                inspector.getId()
        );

        assertThat(result.created()).isFalse();
        assertThat(result.response().idempotentReplay()).isTrue();
        assertThat(result.response().auditId()).isEqualTo(existingAuditId);

        verify(photoStorageService, never()).storeAuditPhoto(any(), any());
        verify(auditRepository, never()).saveAndFlush(any());
    }

    @Test
    void submitAudit_whenConcurrentRetryHitsPrimaryKeyConstraint_recoversCleanlyAndReturnsWinningAudit() {
        UUID racingAuditId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        Audit winningAudit = Audit.builder()
                .auditId(racingAuditId)
                .asset(asset)
                .inspector(inspector)
                .conditionStatus("MAINTENANCE")
                .notes("Bearing vibration detected")
                .gpsCoords("37.7749,-122.4194")
                .clientTimestamp(Instant.parse("2026-11-29T12:00:00Z"))
                .serverReceivedAt(Instant.parse("2026-11-29T12:01:00Z"))
                .photoFilename(racingAuditId + ".jpg")
                .photoContentType("image/jpeg")
                .photoSizeBytes(256L)
                .build();

        // First two checks see empty (simulating race window), third lookup after PK violation sees committed winner
        when(auditRepository.findWithDetailsByAuditId(racingAuditId))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winningAudit));

        when(assetRepository.findById("AST-1001")).thenReturn(Optional.of(asset));
        when(userRepository.findById(inspector.getId())).thenReturn(Optional.of(inspector));
        when(photoStorageService.storeAuditPhoto(any(), any()))
                .thenReturn(new PhotoStorageService.StoredPhoto(racingAuditId + ".jpg", "image/jpeg", 256L));
        when(auditRepository.saveAndFlush(any(Audit.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate primary key audit_id"));

        MockMultipartFile photo = new MockMultipartFile(
                "photo", "bearing.jpg", "image/jpeg", "img".getBytes(StandardCharsets.UTF_8)
        );

        AuditService.AuditSubmissionResult result = auditService.submitAudit(
                racingAuditId.toString(),
                "AST-1001",
                "MAINTENANCE",
                "Bearing vibration detected",
                "37.7749,-122.4194",
                "2026-11-29T12:00:00Z",
                photo,
                inspector.getId()
        );

        assertThat(result.created()).isFalse();
        assertThat(result.response().idempotentReplay()).isTrue();
        assertThat(result.response().auditId()).isEqualTo(racingAuditId);
        assertThat(result.response().conditionStatus()).isEqualTo("MAINTENANCE");
    }
}
