package com.spotify.aidj.repository;

import com.spotify.aidj.domain.SoundclashBattle;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface SoundclashBattleRepository extends ReactiveCrudRepository<SoundclashBattle, String> {
    Mono<SoundclashBattle> findFirstByLoungeIdAndStatusOrderByOpenedAtDesc(String loungeId, String status);
    Flux<SoundclashBattle> findByLoungeIdOrderByOpenedAtDesc(String loungeId);
    Flux<SoundclashBattle> findByStatus(String status);
    Mono<Long> countByLoungeId(String loungeId);
}
