package com.spotify.aidj.service;

import com.spotify.aidj.config.AppProperties;
import com.spotify.aidj.room.LoungeStatus;
import com.spotify.aidj.room.RoomRegistry;
import com.spotify.aidj.room.RoomState;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Drives timed Soundclash resolution and AI auto-advance when a track enters its outro window.
 * A failed/blocked segue is announced once and retried after a short hold, not every tick.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlaybackScheduler {

    private final AppProperties properties;
    private final RoomRegistry roomRegistry;
    private final QueueService queueService;
    private final SoundclashService soundclashService;
    private final ChatService chatService;

    @Scheduled(fixedDelayString = "${app.playback.tick-millis:1000}")
    public void tick() {
        if (!properties.getPlayback().isAutoAdvance()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (RoomState room : roomRegistry.all()) {
            if (!LoungeStatus.LIVE.equals(room.lounge().getStatus())) {
                continue;
            }
            RoomState.ActiveBattle battle = room.activeBattle();
            if (battle != null && battle.closesAt() <= now) {
                soundclashService.autoResolve(room).subscribe(
                        ignored -> {
                        },
                        error -> log.warn("Auto-resolve failed for {}: {}", room.loungeId(), error.getMessage())
                );
            }
            if (!room.lounge().isAutoDj() || room.currentTrack() == null) {
                continue;
            }
            if (room.transitionInProgress() || room.autoAdvanceHeld(now)) {
                continue;
            }
            double currentTs = room.currentTs(now);
            double outroStart = room.currentTrack().getDurationSeconds()
                    - properties.getPlayback().getOutroWindowSeconds();
            if (currentTs < outroStart) {
                continue;
            }
            room.setTransitionInProgress(true);
            String currentTrackId = room.currentTrack().getId();
            queueService.advance(room, null, true).subscribe(
                    response -> {
                        room.setTransitionInProgress(false);
                        room.clearAutoAdvanceHold();
                        log.info("AI DJ advanced {} to {} ({} BPM / {})", room.loungeId(),
                                response.selectedTrackId(),
                                response.matchReason().bpmDeltaPct(),
                                response.matchReason().camelotRelation());
                    },
                    error -> {
                        room.setTransitionInProgress(false);
                        room.holdAutoAdvance(System.currentTimeMillis() + 15_000);
                        log.warn("AI DJ could not advance {}: {}", room.loungeId(), error.getMessage());
                        chatService.postAnnouncement(room,
                                "I couldn't find a BPM- and Camelot-compatible segue for the current track, "
                                        + "so I'm holding the groove rather than breaking the rules. "
                                        + "Add a compatible track to Next Up and I'll take it from there.",
                                currentTrackId, List.of());
                    }
            );
        }
    }
}
