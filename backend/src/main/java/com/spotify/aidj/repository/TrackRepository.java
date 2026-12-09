package com.spotify.aidj.repository;

import com.spotify.aidj.domain.Track;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface TrackRepository extends ReactiveCrudRepository<Track, String> {
    Flux<Track> findAllByOrderByCreatedAtAsc();
}
