package com.ninedots.asset_track_api.dto;

import com.ninedots.asset_track_api.model.Asset;
import com.ninedots.asset_track_api.model.AssetStatus;

import java.time.Instant;

public record AssetResponse(
        String id,
        String name,
        String serialTag,
        AssetStatus status,
        Instant lastUpdatedAt
) {
    public static AssetResponse from(Asset asset) {
        return new AssetResponse(
                asset.getId(),
                asset.getName(),
                asset.getSerialTag(),
                asset.getStatus(),
                asset.getLastUpdatedAt()
        );
    }
}
