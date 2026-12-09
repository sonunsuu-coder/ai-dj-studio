package com.spotify.aidj.repository;

import com.spotify.aidj.domain.TrackTimelineEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface TrackTimelineEventRepository extends ReactiveCrudRepository<TrackTimelineEvent, String> {
    Flux<TrackTimelineEvent> findByTrackIdOrderByTsSecondsAsc(String trackId);
    Mono<Void> deleteByTrackId(String trackId);
}
