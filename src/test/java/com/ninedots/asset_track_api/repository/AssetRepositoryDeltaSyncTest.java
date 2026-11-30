package com.ninedots.asset_track_api.repository;

import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;
import com.ninedots.asset_track_api.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AssetRepositoryDeltaSyncTest {

    @Autowired
    private AssetRepository assetRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void findByAssignedToUserIdAndLastUpdatedAtAfter_respectsStrictWatermarkBoundaryAndUserIsolation() {
        User inspectorA = userRepository.save(User.builder()
                .username("delta_inspector_a")
                .email("delta_a@assettrack.com")
                .passwordHash("hash")
                .fullName("Delta Inspector A")
                .role("INSPECTOR")
                .build());

        User inspectorB = userRepository.save(User.builder()
                .username("delta_inspector_b")
                .email("delta_b@assettrack.com")
                .passwordHash("hash")
                .fullName("Delta Inspector B")
                .role("INSPECTOR")
                .build());

        Instant watermark = Instant.parse("2026-11-30T10:00:00Z");

        // 1. Older than watermark (excluded)
        assetRepository.save(new Asset("AST-DELTA-1", "Old Pump", "TAG-D1", AssetStatus.ACTIVE,
                Instant.parse("2026-11-30T09:59:59Z"), inspectorA));
        // 2. Exactly equal to watermark (excluded — strict 'after' semantics prevents re-fetching watermark record)
        assetRepository.save(new Asset("AST-DELTA-2", "Boundary Pump", "TAG-D2", AssetStatus.ACTIVE,
                watermark, inspectorA));
        // 3. Strictly newer than watermark for inspectorA (included)
        assetRepository.save(new Asset("AST-DELTA-3", "Updated Valve", "TAG-D3", AssetStatus.MAINTENANCE,
                Instant.parse("2026-11-30T10:00:01Z"), inspectorA));
        // 4. Strictly newer than watermark, but assigned to inspectorB (excluded for inspectorA)
        assetRepository.save(new Asset("AST-DELTA-4", "Other User Asset", "TAG-D4", AssetStatus.ACTIVE,
                Instant.parse("2026-11-30T11:00:00Z"), inspectorB));
        assetRepository.flush();

        Page<Asset> deltaForInspectorA = assetRepository.findByAssignedToUser_IdAndLastUpdatedAtAfter(
                inspectorA.getId(),
                watermark,
                PageRequest.of(0, 10, Sort.by("lastUpdatedAt").ascending())
        );

        assertThat(deltaForInspectorA.getTotalElements()).isEqualTo(1);
        assertThat(deltaForInspectorA.getContent().getFirst().getId()).isEqualTo("AST-DELTA-3");
    }
}
