package com.scare.backend.global.security;

import com.scare.backend.domain.user.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Encoders;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenProviderTests {

    private SecretKey key;
    private JwtTokenProvider provider;

    @BeforeEach
    void setUp() {
        key = Jwts.SIG.HS256.key().build();
        provider = new JwtTokenProvider(Encoders.BASE64.encode(key.getEncoded()));
    }

    @Test
    void accessTokenContainsIdentityAndExpiresInFifteenMinutes() {
        String token = provider.createAccessToken(1L, "user@example.com", Role.ROLE_ADMIN);
        var claims = provider.parseClaims(token);
        assertEquals(new JwtPrincipal(1L, "user@example.com", Role.ROLE_ADMIN),
                provider.parseAccessToken(token));
        assertEquals(900_000L, claims.getExpiration().getTime() - claims.getIssuedAt().getTime());
        assertTrue(provider.validateToken(token));
        assertFalse(provider.isTokenExpired(token));
        assertEquals("HS256", Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getHeader().getAlgorithm());
    }

    @Test
    void refreshTokensExpireInThirtyMinutesAndCannotAuthenticateAsAccessTokens() {
        String token = provider.createRefreshToken(1L);
        var claims = provider.parseClaims(token);
        assertEquals(1_800_000L, claims.getExpiration().getTime() - claims.getIssuedAt().getTime());
        assertTrue(provider.validateToken(token));
        assertThrows(io.jsonwebtoken.JwtException.class, () -> provider.parseAccessToken(token));
        assertNotEquals(token, provider.createRefreshToken(1L));
    }

    @Test
    void expiredTokensAreRejectedAndReportedAsExpired() {
        String token = Jwts.builder().expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256).compact();
        assertFalse(provider.validateToken(token));
        assertTrue(provider.isTokenExpired(token));
    }

    @Test
    void malformedTokensAndTokensSignedByAnotherKeyAreRejected() {
        assertFalse(provider.validateToken("invalid"));
        assertFalse(provider.validateToken(null));
        var other = new JwtTokenProvider("");
        assertFalse(provider.validateToken(other.createRefreshToken(1L)));
        assertThrows(io.jsonwebtoken.JwtException.class, () -> provider.isTokenExpired("invalid"));
    }

    @Test
    void missingExpirationAndOtherAlgorithmsAreRejected() {
        assertFalse(provider.validateToken(Jwts.builder().subject("1")
                .signWith(key, Jwts.SIG.HS256).compact()));
        SecretKey largerKey = Jwts.SIG.HS512.key().build();
        var largerProvider = new JwtTokenProvider(Encoders.BASE64.encode(largerKey.getEncoded()));
        String token = Jwts.builder().expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(largerKey, Jwts.SIG.HS512).compact();
        assertFalse(largerProvider.validateToken(token));
    }

    @Test
    void shortSecretsFailAtInitialization() {
        assertThrows(io.jsonwebtoken.security.WeakKeyException.class,
                () -> new JwtTokenProvider(Encoders.BASE64.encode(new byte[16])));
    }
}
