package com.spotify.aidj.repository;

import com.spotify.aidj.domain.QueueEntry;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface QueueEntryRepository extends ReactiveCrudRepository<QueueEntry, String> {
    Flux<QueueEntry> findByLoungeIdOrderByQueuePositionAsc(String loungeId);
    Mono<Void> deleteByLoungeId(String loungeId);
    Mono<Void> deleteByLoungeIdAndTrackId(String loungeId, String trackId);
    Mono<Long> countByLoungeId(String loungeId);
}
