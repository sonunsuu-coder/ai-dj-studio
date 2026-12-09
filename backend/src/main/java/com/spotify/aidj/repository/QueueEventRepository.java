package com.spotify.aidj.repository;

import com.spotify.aidj.domain.QueueEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface QueueEventRepository extends ReactiveCrudRepository<QueueEvent, String> {
    Flux<QueueEvent> findByLoungeIdOrderByCreatedAtAsc(String loungeId);
    Flux<QueueEvent> findByLoungeIdAndEventType(String loungeId, String eventType);
    Mono<Long> countByLoungeId(String loungeId);
    Mono<Long> countByLoungeIdAndEventType(String loungeId, String eventType);
}
