package com.spotify.aidj.service;

import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QueueService {

    private static final int MAX_QUEUE = 50;

    private final TrackService trackService;
    private final DjLoungeRepository loungeRepository;
    private final AiDjService aiDjService;
    private final ChatService chatService;
    private final EventLogService eventLogService;
    private final InteractionService interactionService;
    private final QueueSnapshotService queueSnapshotService;

    public Mono<LoungeDtos.LoungeState> addTrack(RoomState room, AuthUser user, String trackId) {
        requireMember(room, user);
        if (room.lounge().isLocked() && !room.canControl(user)) {
            return Mono.error(ApiException.forbidden("Queue additions are locked by the host"));
        }
        return trackService.requireTrack(trackId).map(track -> {
            if (room.currentTrack() != null && room.currentTrack().getId().equals(trackId)) {
                throw ApiException.conflict("already_playing", "That track is already playing");
            }
            if (room.queue().stream().anyMatch(item -> item.trackId().equals(trackId))) {
                throw ApiException.conflict("already_queued", "That track is already in Next Up");
            }
            if (room.queue().size() >= MAX_QUEUE) {
                throw ApiException.conflict("queue_full", "Next Up is full");
            }
            long now = System.currentTimeMillis();
            room.lock().lock();
            try {
                long position = room.queueUnsafe().stream()
                        .mapToLong(RoomState.QueueItem::position).max().orElse(0) + 1000;
                RoomState.QueueItem item = new RoomState.QueueItem(
                        "qu_" + shortId(), track.getId(), position, 0, user.id(), user.displayName(), now, track);
                room.queueUnsafe().add(item);
                room.bumpVersion();
                room.markQueueDirty();
                room.touch();
            } finally {
                room.lock().unlock();
            }
            eventLogService.append(room.loungeId(), user.id(), "queue_add", Map.of("trackId", trackId));
            broadcastQueue(room, "add");
            return room.snapshot(user);
        });
    }

    public LoungeDtos.LoungeState vote(RoomState room, AuthUser user, String trackId) {
        requireMember(room, user);
        room.lock().lock();
        try {
            RoomState.QueueItem item = find(room, trackId);
            Set<String> voters = room.votesFor(trackId);
            voters.add(user.id());
            int count = voters.size();
            int index = room.queueUnsafe().indexOf(item);
            room.queueUnsafe().set(index, item.withVotes(count));
            reorder(room);
            room.bumpVersion();
            room.markQueueDirty();
            room.touch();
        } finally {
            room.lock().unlock();
        }
        eventLogService.append(room.loungeId(), user.id(), "vote", Map.of("trackId", trackId));
        broadcastQueue(room, "vote");
        return room.snapshot(user);
    }

    public LoungeDtos.LoungeState promote(RoomState room, AuthUser user, String trackId) {
        requireControl(room, user);
        room.lock().lock();
        try {
            RoomState.QueueItem item = find(room, trackId);
            List<RoomState.QueueItem> items = new ArrayList<>(room.queueUnsafe());
            items.remove(item);
            items.add(0, item);
            assignPositions(room, items);
            room.bumpVersion();
            room.markQueueDirty();
            room.touch();
        } finally {
            room.lock().unlock();
        }
        eventLogService.append(room.loungeId(), user.id(), "queue_promote", Map.of("trackId", trackId));
        broadcastQueue(room, "promote");
        return room.snapshot(user);
    }

    public LoungeDtos.LoungeState remove(RoomState room, AuthUser user, String trackId) {
        requireControl(room, user);
        room.lock().lock();
        try {
            RoomState.QueueItem item = find(room, trackId);
            room.queueUnsafe().remove(item);
            room.clearVotes(trackId);
            room.bumpVersion();
            room.markQueueDirty();
            room.touch();
        } finally {
            room.lock().unlock();
        }
        eventLogService.append(room.loungeId(), user.id(), "queue_remove", Map.of("trackId", trackId));
        broadcastQueue(room, "remove");
        return room.snapshot(user);
    }

    public Mono<AiDtos.SegueResponse> advance(RoomState room, AuthUser user, boolean automatic) {
        if (!automatic) {
            requireControl(room, user);
        }
        return aiDjService.selectForPlayback(room)
                .flatMap(decision -> applySegue(room, decision, user));
    }

    private Mono<AiDtos.SegueResponse> applySegue(RoomState room, AiDjService.SegueDecision decision,
                                                  AuthUser user) {
        long now = System.currentTimeMillis();
        Track previous;
        int playedSeconds;
        boolean completed;
        room.lock().lock();
        try {
            previous = room.currentTrack();
            playedSeconds = previous == null ? 0
                    : (int) Math.min(previous.getDurationSeconds(), room.currentTs(now));
            completed = previous != null && playedSeconds >= (previous.getDurationSeconds() * 0.8);
            room.queueUnsafe().removeIf(item -> item.trackId().equals(decision.selected().getId()));
            room.setCurrentTrack(decision.selected(), now);
            if (previous != null) {
                room.addRecentTrack(previous.getId());
            }
            room.bumpVersion();
            room.markQueueDirty();
            room.touch();
        } finally {
            room.lock().unlock();
        }

        DjLounge lounge = room.lounge();
        lounge.setCurrentTrackId(decision.selected().getId());
        lounge.setCurrentTrackStartedAt(now);
        final Track previousTrack = previous;
        final int finalPlayed = playedSeconds;
        final boolean finalCompleted = completed;

        return loungeRepository.save(lounge)
                .flatMap(saved -> {
                    room.setLounge(saved);
                    if (previousTrack != null) {
                        interactionService.recordForRoom(room, previousTrack, finalPlayed, finalCompleted);
                    }
                    eventLogService.append(room.loungeId(), user == null ? null : user.id(), "segue",
                            Map.of("fromTrackId", previousTrack == null ? "" : previousTrack.getId(),
                                    "toTrackId", decision.selected().getId(),
                                    "matchReason", decision.reason(),
                                    "automatic", user == null));
                    chatService.postAnnouncement(room, decision.script().text(),
                            decision.selected().getId(), decision.script().sourceEvents());
                    broadcastQueue(room, "segue");
                    return queueSnapshotService.persistNow(room)
                            .then(Mono.fromSupplier(() -> {
                                AiDtos.SegueResponse response = aiDjService.toResponse(decision);
                                room.broadcast("lounge.ai.segue", response);
                                return response;
                            }));
                });
    }

    public void broadcastQueue(RoomState room, String reason) {
        LoungeDtos.LoungeState state = room.snapshot(null);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("queue", state.queue());
        payload.put("nowPlaying", state.nowPlaying());
        payload.put("reason", reason);
        payload.put("version", state.version());
        room.broadcast("lounge.queue.update", payload);
    }

    private RoomState.QueueItem find(RoomState room, String trackId) {
        return room.queueUnsafe().stream()
                .filter(item -> item.trackId().equals(trackId))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("queue_item_not_found", "Track is not in Next Up"));
    }

    private void reorder(RoomState room) {
        List<RoomState.QueueItem> items = new ArrayList<>(room.queueUnsafe());
        items.sort(Comparator.comparingInt(RoomState.QueueItem::voteCount).reversed()
                .thenComparingLong(RoomState.QueueItem::position)
                .thenComparing(RoomState.QueueItem::trackId));
        assignPositions(room, items);
    }

    private void assignPositions(RoomState room, List<RoomState.QueueItem> items) {
        long position = 1000;
        List<RoomState.QueueItem> reordered = new ArrayList<>();
        for (RoomState.QueueItem item : items) {
            reordered.add(item.withPosition(position));
            position += 1000;
        }
        room.replaceQueue(reordered);
    }

    private void requireMember(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !room.isMember(user.id())) {
            throw ApiException.forbidden("Join this lounge before mutating the queue");
        }
    }

    private void requireControl(RoomState room, AuthUser user) {
        if (!room.canControl(user)) {
            throw ApiException.forbidden("Only the Host or a Co-DJ can perform this action");
        }
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
