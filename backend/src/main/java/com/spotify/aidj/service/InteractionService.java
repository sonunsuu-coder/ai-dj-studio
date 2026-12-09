package com.spotify.aidj.service;

import com.spotify.aidj.domain.Interaction;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.room.RoomState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class InteractionService {

    private final PersistenceBuffer persistenceBuffer;

    public void recordForRoom(RoomState room, Track track, int playedSeconds, boolean completed) {
        if (track == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (String userId : room.presentUserIds()) {
            record(userId, track.getId(), room.loungeId(), playedSeconds, completed, false, now);
        }
    }

    public void record(String userId, String trackId, String loungeId, int playedSeconds,
                       boolean completed, boolean liked) {
        record(userId, trackId, loungeId, playedSeconds, completed, liked, System.currentTimeMillis());
    }

    public void record(String userId, String trackId, String loungeId, int playedSeconds,
                       boolean completed, boolean liked, long createdAt) {
        persistenceBuffer.enqueueInteraction(Interaction.builder()
                .id("ix_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14))
                .userId(userId)
                .trackId(trackId)
                .loungeId(loungeId)
                .playedSeconds(Math.max(0, playedSeconds))
                .completed(completed)
                .liked(liked)
                .createdAt(createdAt)
                .build());
    }

    public Mono<Void> flush() {
        return persistenceBuffer.flushNow();
    }
}
