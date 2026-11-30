package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.dto.AssetResponse;
import com.ninedots.asset_track_api.dto.PagedResponse;
import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.model.User;
import com.ninedots.asset_track_api.repository.AssetRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssetServiceUnitTest {

    @Mock
    private AssetRepository assetRepository;

    @InjectMocks
    private AssetService assetService;

    @Test
    void getAssets_withUpdatedSince_parsesOffsetlessUtcAndQueriesDeltaRepositoryMethod() {
        UUID inspectorId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        User inspector = User.builder().id(inspectorId).username("inspector1").build();
        Asset deltaAsset = new Asset(
                "AST-1005",
                "Main Electrical Switchgear Panel",
                "TAG-8845-SUB",
                AssetStatus.ACTIVE,
                Instant.parse("2026-11-30T01:00:00Z"),
                inspector
        );

        Instant expectedWatermark = Instant.parse("2026-11-30T00:37:09Z");
        when(assetRepository.findByAssignedToUser_IdAndLastUpdatedAtAfter(
                eq(inspectorId),
                eq(expectedWatermark),
                any(Pageable.class)
        )).thenReturn(new PageImpl<>(List.of(deltaAsset)));

        PagedResponse<AssetResponse> response = assetService.getAssets(
                inspectorId,
                0,
                10,
                "lastUpdatedAt",
                "asc",
                "2026-11-30T00:37:09.000"
        );

        assertThat(response.totalElements()).isEqualTo(1);
        assertThat(response.content().getFirst().id()).isEqualTo("AST-1005");
        assertThat(response.content().getFirst().assignedToUserId()).isEqualTo(inspectorId);

        verify(assetRepository, never()).findByAssignedToUser_Id(any(), any());
    }

    @Test
    void updateAssetFromAudit_transitionsAssetStatusAndAdvancesLastUpdatedAtWatermark() {
        UUID inspectorId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        User inspector = User.builder().id(inspectorId).username("inspector1").build();
        Asset existingAsset = new Asset(
                "AST-1002",
                "Backup Diesel Generator 50kVA",
                "TAG-8842-WH1",
                AssetStatus.ACTIVE,
                Instant.parse("2026-11-21T10:30:00Z"),
                inspector
        );

        Instant auditServerTime = Instant.parse("2026-11-30T13:00:00Z");
        when(assetRepository.findById("AST-1002")).thenReturn(Optional.of(existingAsset));
        when(assetRepository.save(any(Asset.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AssetResponse updated = assetService.updateAssetFromAudit("AST-1002", "Needs Repair", auditServerTime);

        assertThat(updated.status()).isEqualTo(AssetStatus.MAINTENANCE);
        assertThat(updated.lastUpdatedAt()).isEqualTo(auditServerTime);
        assertThat(AssetService.resolveAssetStatus("GOOD", AssetStatus.MAINTENANCE)).isEqualTo(AssetStatus.ACTIVE);
        assertThat(AssetService.resolveAssetStatus("OUT_OF_SERVICE", AssetStatus.ACTIVE)).isEqualTo(AssetStatus.RETIRED);
    }
}
