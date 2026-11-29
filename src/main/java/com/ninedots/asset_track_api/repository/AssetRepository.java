package com.ninedots.asset_track_api.repository;

import com.ninedots.asset_track_api.model.Asset;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public interface AssetRepository extends JpaRepository<Asset, String> {

    Page<Asset> findByLastUpdatedAtAfter(Instant updatedSince, Pageable pageable);
}
