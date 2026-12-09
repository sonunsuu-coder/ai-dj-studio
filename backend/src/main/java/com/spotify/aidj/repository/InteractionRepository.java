package com.spotify.aidj.repository;

import com.spotify.aidj.domain.Interaction;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface InteractionRepository extends ReactiveCrudRepository<Interaction, String> {
    Flux<Interaction> findByUserIdOrderByCreatedAtDesc(String userId);
    Flux<Interaction> findByLoungeId(String loungeId);
    Flux<Interaction> findAll();
    Mono<Long> countByUserId(String userId);
    Mono<Long> countByTrackId(String trackId);
    Mono<Boolean> existsByUserIdAndTrackId(String userId, String trackId);
}
