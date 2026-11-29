package com.ninedots.asset_track_api.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.ninedots.asset_track_api.config.JwtProperties;
import com.ninedots.asset_track_api.model.User;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class JwtService {

    public static final String CLAIM_TOKEN_TYPE = "token_type";
    public static final String TOKEN_TYPE_ACCESS = "access";
    public static final String TOKEN_TYPE_REFRESH = "refresh";

    private final JwtProperties jwtProperties;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder accessJwtDecoder;
    private final JwtDecoder refreshJwtDecoder;

    public JwtService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        SecretKey secretKey = deriveHmacKey(jwtProperties.getSecret());
        this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(secretKey));
        this.accessJwtDecoder = buildDecoder(secretKey, TOKEN_TYPE_ACCESS);
        this.refreshJwtDecoder = buildDecoder(secretKey, TOKEN_TYPE_REFRESH);
    }

    public record IssuedToken(String token, long expiresInSeconds, Instant expiresAt) {
    }

    public IssuedToken generateAccessToken(User user) {
        return generateToken(user, TOKEN_TYPE_ACCESS, jwtProperties.getAccessTokenExpirationSeconds());
    }

    public IssuedToken generateRefreshToken(User user) {
        return generateToken(user, TOKEN_TYPE_REFRESH, jwtProperties.getRefreshTokenExpirationSeconds());
    }

    public Jwt decodeAccessToken(String token) {
        return accessJwtDecoder.decode(token);
    }

    public Jwt decodeRefreshToken(String token) throws JwtException {
        return refreshJwtDecoder.decode(token);
    }

    public JwtDecoder getAccessJwtDecoder() {
        return accessJwtDecoder;
    }

    private IssuedToken generateToken(User user, String tokenType, long ttlSeconds) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .issuer("asset-track-api")
                .issuedAt(now)
                .expiresAt(expiresAt)
                .subject(user.getId().toString())
                .claim("username", user.getUsername())
                .claim("email", user.getEmail())
                .claim("role", user.getRole())
                .claim("roles", List.of(user.getRole()))
                .claim(CLAIM_TOKEN_TYPE, tokenType)
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String encoded = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(encoded, ttlSeconds, expiresAt);
    }

    private static JwtDecoder buildDecoder(SecretKey secretKey, String expectedTokenType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        OAuth2TokenValidator<Jwt> typeValidator = jwt -> {
            String type = jwt.getClaimAsString(CLAIM_TOKEN_TYPE);
            if (expectedTokenType.equals(type)) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Invalid token_type claim; expected " + expectedTokenType, null)
            );
        };

        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer("asset-track-api"),
                typeValidator
        ));
        return decoder;
    }

    private static SecretKey deriveHmacKey(String rawSecret) {
        byte[] keyBytes = (rawSecret == null ? "" : rawSecret).getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            try {
                keyBytes = MessageDigest.getInstance("SHA-256").digest(keyBytes);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 algorithm not available", e);
            }
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }
}
