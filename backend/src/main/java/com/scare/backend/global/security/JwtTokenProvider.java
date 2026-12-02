package com.scare.backend.global.security;

import com.scare.backend.domain.user.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.io.Encoders;
import io.jsonwebtoken.security.Keys;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JwtTokenProvider {

    private static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(15);
    private static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofMinutes(30);
    private final SecretKey key;
    private final JwtParser parser;

    public JwtTokenProvider(@Value("${jwt.secret:}") String base64Secret) {
        String secret = base64Secret.isBlank()
                ? Encoders.BASE64.encode(Jwts.SIG.HS256.key().build().getEncoded())
                : base64Secret;
        byte[] decoded = Decoders.BASE64.decode(secret);
        Keys.hmacShaKeyFor(decoded); // Reject keys shorter than 256 bits.
        key = new SecretKeySpec(decoded, "HmacSHA256");
        parser = Jwts.parser().verifyWith(key)
                .sig().clear().add(Jwts.SIG.HS256).and().build();
    }

    public String createAccessToken(Long userId, String email, Role role) {
        Objects.requireNonNull(userId, "userId is required");
        Objects.requireNonNull(email, "email is required");
        Objects.requireNonNull(role, "role is required");
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("userId", userId)
                .claim("email", email)
                .claim("role", role.name())
                .claim("tokenType", "ACCESS")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ACCESS_TOKEN_LIFETIME)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public String createRefreshToken(Long userId) {
        return createRefreshToken(userId, null);
    }

    public String createRefreshToken(Long userId, Instant rememberedUntil) {
        Objects.requireNonNull(userId, "userId is required");
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .claim("userId", userId)
                .claim("tokenType", "REFRESH")
                .issuedAt(Date.from(now))
                .claim("rememberedUntil", rememberedUntil == null ? null : rememberedUntil.getEpochSecond())
                .expiration(Date.from(rememberedUntil == null ? now.plus(REFRESH_TOKEN_LIFETIME) : rememberedUntil))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /** Parses and verifies the signature, algorithm and expiration. */
    public Claims parseClaims(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        if (claims.getExpiration() == null) {
            throw new MalformedJwtException("Token expiration is required");
        }
        return claims;
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    /** Invalid tokens throw an exception rather than being classified as expired. */
    public boolean isTokenExpired(String token) {
        try {
            parseClaims(token);
            return false;
        } catch (ExpiredJwtException exception) {
            return true;
        }
    }

    public JwtPrincipal parseAccessToken(String token) {
        Claims claims = parseClaims(token);
        if (!"ACCESS".equals(claims.get("tokenType", String.class))) {
            throw new MalformedJwtException("Access token is required");
        }
        Long userId = claims.get("userId", Long.class);
        String email = claims.get("email", String.class);
        String role = claims.get("role", String.class);
        if (userId == null || userId <= 0 || email == null || email.isBlank() || role == null) {
            throw new MalformedJwtException("Required authentication claims are missing");
        }
        return new JwtPrincipal(userId, email, Role.valueOf(role));
    }

    public Claims parseRefreshToken(String token) {
        Claims claims = parseClaims(token);
        Long userId = claims.get("userId", Long.class);
        if (!"REFRESH".equals(claims.get("tokenType", String.class))
                || userId == null || userId <= 0 || claims.getId() == null) {
            throw new MalformedJwtException("Refresh token is required");
        }
        return claims;
    }
}
