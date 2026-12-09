package com.spotify.aidj.service;

import com.spotify.aidj.config.AppProperties;
import com.spotify.aidj.domain.RefreshToken;
import com.spotify.aidj.domain.User;
import com.spotify.aidj.dto.AuthDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.RefreshTokenRepository;
import com.spotify.aidj.repository.UserRepository;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.JwtService;
import com.spotify.aidj.security.Roles;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AppProperties properties;

    @Transactional
    public Mono<AuthDtos.TokenResponse> register(AuthDtos.RegisterRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        return userRepository.existsByEmail(email)
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(ApiException.conflict("email_taken", "An account with that email already exists"));
                    }
                    User user = User.builder()
                            .id("u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16))
                            .email(email)
                            .displayName(InputSanitizer.plain(request.displayName(), 80))
                            .passwordHash(passwordEncoder.encode(request.password()))
                            .role(Roles.LISTENER)
                            .createdAt(System.currentTimeMillis())
                            .build();
                    return userRepository.save(user)
                            .onErrorMap(DataIntegrityViolationException.class,
                                    ex -> ApiException.conflict("email_taken", "An account with that email already exists"))
                            .flatMap(this::issueTokens);
                });
    }

    public Mono<AuthDtos.TokenResponse> login(AuthDtos.LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        return userRepository.findByEmail(email)
                .filter(user -> passwordEncoder.matches(request.password(), user.getPasswordHash()))
                .switchIfEmpty(Mono.error(ApiException.unauthorized("Invalid email or password")))
                .flatMap(this::issueTokens);
    }

    @Transactional
    public Mono<AuthDtos.TokenResponse> refresh(String rawRefreshToken) {
        String hash = hashToken(rawRefreshToken);
        long now = System.currentTimeMillis();
        return refreshTokenRepository.findByTokenHash(hash)
                .filter(token -> !token.isRevoked() && token.getExpiresAt() > now)
                .switchIfEmpty(Mono.error(ApiException.unauthorized("Refresh token is invalid or expired")))
                .flatMap(token -> {
                    token.setRevoked(true);
                    return refreshTokenRepository.save(token)
                            .then(userRepository.findById(token.getUserId()))
                            .switchIfEmpty(Mono.error(ApiException.unauthorized("Account no longer exists")))
                            .flatMap(this::issueTokens);
                });
    }

    public Mono<Void> logout(String rawRefreshToken) {
        String hash = hashToken(rawRefreshToken);
        return refreshTokenRepository.findByTokenHash(hash)
                .flatMap(token -> {
                    token.setRevoked(true);
                    return refreshTokenRepository.save(token);
                })
                .then();
    }

    public Mono<AuthDtos.UserView> me(AuthUser authUser) {
        return userRepository.findById(authUser.id())
                .switchIfEmpty(Mono.error(ApiException.unauthorized("Account no longer exists")))
                .map(this::toView);
    }

    public Mono<User> requireUser(String userId) {
        return userRepository.findById(userId)
                .switchIfEmpty(Mono.error(ApiException.notFound("user_not_found", "User not found")));
    }

    public AuthUser toAuthUser(User user) {
        return new AuthUser(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole());
    }

    public AuthDtos.UserView toView(User user) {
        return new AuthDtos.UserView(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRole(), user.getCreatedAt());
    }

    private Mono<AuthDtos.TokenResponse> issueTokens(User user) {
        String accessToken = jwtService.issueAccessToken(toAuthUser(user));
        String rawRefresh = generateRefreshToken();
        long now = System.currentTimeMillis();
        long expiresAt = now + (Math.max(1, properties.getJwt().getRefreshTokenDays()) * 86_400_000L);
        RefreshToken refreshToken = RefreshToken.builder()
                .id("rt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20))
                .userId(user.getId())
                .tokenHash(hashToken(rawRefresh))
                .expiresAt(expiresAt)
                .revoked(false)
                .createdAt(now)
                .build();
        return refreshTokenRepository.save(refreshToken)
                .map(saved -> new AuthDtos.TokenResponse(
                        accessToken,
                        rawRefresh,
                        "Bearer",
                        jwtService.accessTokenSeconds(),
                        toView(user)
                ));
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[48];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
