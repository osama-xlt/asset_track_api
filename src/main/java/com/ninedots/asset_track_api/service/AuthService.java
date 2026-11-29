package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.dto.AuthResponse;
import com.ninedots.asset_track_api.dto.LoginRequest;
import com.ninedots.asset_track_api.dto.RefreshTokenRequest;
import com.ninedots.asset_track_api.exception.ApiException;
import com.ninedots.asset_track_api.model.User;
import com.ninedots.asset_track_api.repository.UserRepository;
import com.ninedots.asset_track_api.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String identifier = request.resolvedIdentifier();
        if (identifier == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Either username or email is required");
        }

        User user = userRepository.findByIdentifier(identifier)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        return issueTokensForUser(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshTokenRequest request) {
        Jwt decoded;
        try {
            decoded = jwtService.decodeRefreshToken(request.refreshToken());
        } catch (JwtException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token");
        }

        UUID userId;
        try {
            userId = UUID.fromString(decoded.getSubject());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid token subject");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Inspector account no longer exists"));

        return issueTokensForUser(user);
    }

    private AuthResponse issueTokensForUser(User user) {
        JwtService.IssuedToken accessToken = jwtService.generateAccessToken(user);
        JwtService.IssuedToken refreshToken = jwtService.generateRefreshToken(user);

        return new AuthResponse(
                accessToken.token(),
                refreshToken.token(),
                "Bearer",
                accessToken.expiresInSeconds(),
                accessToken.expiresAt(),
                refreshToken.expiresInSeconds(),
                refreshToken.expiresAt(),
                new AuthResponse.UserSummary(
                        user.getId(),
                        user.getUsername(),
                        user.getEmail(),
                        user.getFullName(),
                        user.getRole()
                )
        );
    }
}
