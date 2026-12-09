package com.spotify.aidj.repository;

import com.spotify.aidj.domain.SoundclashCandidate;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface SoundclashCandidateRepository extends ReactiveCrudRepository<SoundclashCandidate, String> {
    Flux<SoundclashCandidate> findByBattleId(String battleId);
    Mono<Void> deleteByBattleId(String battleId);
}
