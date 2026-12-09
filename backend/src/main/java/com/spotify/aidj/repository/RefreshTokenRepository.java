package com.spotify.aidj.repository;

import com.spotify.aidj.domain.RefreshToken;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

public interface RefreshTokenRepository extends ReactiveCrudRepository<RefreshToken, String> {
    Mono<RefreshToken> findByTokenHash(String tokenHash);
    Mono<Void> deleteByUserId(String userId);
    Mono<Void> deleteByExpiresAtLessThan(long now);
}
