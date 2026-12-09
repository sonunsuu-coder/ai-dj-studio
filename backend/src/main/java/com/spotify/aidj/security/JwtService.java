package com.spotify.aidj.security;

import com.spotify.aidj.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;

@Slf4j
@Service
public class JwtService {

    private final SecretKey key;
    private final long accessTokenMillis;

    public JwtService(AppProperties properties) {
        AppProperties.Jwt jwt = properties.getJwt();
        String secret = jwt.getSecret();
        if (secret == null || secret.isBlank()) {
            byte[] random = new byte[64];
            new SecureRandom().nextBytes(random);
            this.key = Keys.hmacShaKeyFor(random);
            log.warn("JWT_SECRET is not set. Generated an ephemeral signing key; tokens will be invalid after restart.");
        } else {
            byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
            if (bytes.length < 32) {
                throw new IllegalStateException("JWT_SECRET must be at least 32 bytes long");
            }
            this.key = Keys.hmacShaKeyFor(bytes);
        }
        this.accessTokenMillis = Math.max(1, jwt.getAccessTokenMinutes()) * 60_000L;
    }

    public String issueAccessToken(AuthUser user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.id())
                .claim("email", user.email())
                .claim("name", user.displayName())
                .claim("role", user.role())
                .claim("type", "access")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessTokenMillis)))
                .signWith(key)
                .compact();
    }

    public AuthUser parseAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!"access".equals(claims.get("type", String.class))) {
            throw new IllegalArgumentException("Not an access token");
        }
        return new AuthUser(
                claims.getSubject(),
                claims.get("email", String.class),
                claims.get("name", String.class),
                claims.get("role", String.class)
        );
    }

    public long accessTokenSeconds() {
        return accessTokenMillis / 1000L;
    }
}
