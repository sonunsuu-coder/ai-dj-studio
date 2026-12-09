package com.spotify.aidj.service;

import com.spotify.aidj.domain.QueueEntry;
import com.spotify.aidj.repository.QueueEntryRepository;
import com.spotify.aidj.room.RoomRegistry;
import com.spotify.aidj.room.RoomState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Writes the authoritative in-memory queue snapshot to queue_entries at most once a second.
 * Votes are broadcast immediately; only the durable snapshot is batched.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QueueSnapshotService {

    private final RoomRegistry roomRegistry;
    private final QueueEntryRepository queueEntryRepository;
    private final ConcurrentMap<String, AtomicBoolean> inFlight = new ConcurrentHashMap<>();

    @Scheduled(fixedDelay = 1000)
    public void scheduledFlush() {
        for (RoomState room : roomRegistry.all()) {
            if (room.queueDirty()) {
                persistNow(room).subscribe(
                        ignored -> {
                        },
                        error -> log.warn("Queue snapshot failed for {}: {}", room.loungeId(), error.getMessage())
                );
            }
        }
    }

    public Mono<Void> persistNow(RoomState room) {
        AtomicBoolean flag = inFlight.computeIfAbsent(room.loungeId(), key -> new AtomicBoolean(false));
        if (!flag.compareAndSet(false, true)) {
            return Mono.empty();
        }
        List<QueueEntry> entries = room.queue().stream()
                .map(item -> QueueEntry.builder()
                        .id(item.entryId())
                        .loungeId(room.loungeId())
                        .trackId(item.trackId())
                        .queuePosition(item.position())
                        .voteCount(item.voteCount())
                        .addedByUserId(item.addedByUserId())
                        .createdAt(item.addedAt())
                        .build())
                .toList();
        return queueEntryRepository.deleteByLoungeId(room.loungeId())
                .then(queueEntryRepository.saveAll(entries).then())
                .doOnSuccess(ignored -> room.clearQueueDirty())
                .doFinally(signal -> flag.set(false))
                .onErrorResume(error -> {
                    log.warn("Could not persist queue for {}: {}", room.loungeId(), error.getMessage());
                    return Mono.empty();
                });
    }
}
