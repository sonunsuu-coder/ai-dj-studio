package com.spotify.aidj.repository;

import com.spotify.aidj.domain.DjLounge;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;

public interface DjLoungeRepository extends ReactiveCrudRepository<DjLounge, String> {
    Mono<DjLounge> findByInviteCode(String inviteCode);
    Flux<DjLounge> findByStatusIn(Collection<String> statuses);
    Flux<DjLounge> findByHostUserIdOrderByCreatedAtDesc(String hostUserId);
    Flux<DjLounge> findAllByOrderByCreatedAtDesc();
}
