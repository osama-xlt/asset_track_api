package com.ninedots.asset_track_api.repository;

import com.ninedots.asset_track_api.model.Asset;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface AssetRepository extends JpaRepository<Asset, String> {

    Page<Asset> findByAssignedToUser_Id(UUID userId, Pageable pageable);

    Page<Asset> findByAssignedToUser_IdAndLastUpdatedAtAfter(UUID userId, Instant updatedSince, Pageable pageable);
}
