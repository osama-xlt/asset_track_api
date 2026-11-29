package com.ninedots.asset_track_api.dto;

import java.time.Instant;
import java.util.UUID;

public record AuthResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        Instant expiresAt,
        long refreshExpiresIn,
        Instant refreshExpiresAt,
        UserSummary user
) {
    public record UserSummary(
            UUID id,
            String username,
            String email,
            String fullName,
            String role
    ) {
    }
}
