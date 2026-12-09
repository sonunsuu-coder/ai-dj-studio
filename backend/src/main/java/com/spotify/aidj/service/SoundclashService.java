package com.spotify.aidj.service;

import com.spotify.aidj.domain.SoundclashBattle;
import com.spotify.aidj.domain.SoundclashCandidate;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.SoundclashBattleRepository;
import com.spotify.aidj.repository.SoundclashCandidateRepository;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SoundclashService {

    private static final int MAX_CANDIDATES = 4;

    private final TrackService trackService;
    private final SoundclashBattleRepository battleRepository;
    private final SoundclashCandidateRepository candidateRepository;
    private final EventLogService eventLogService;
    private final ChatService chatService;
    private final QueueService queueService;
    private final QueueSnapshotService queueSnapshotService;

    public Mono<LoungeDtos.LoungeState> submitCandidate(RoomState room, AuthUser user, String trackId) {
        requireMember(room, user);
        if (!room.lounge().isSoundclashEnabled()) {
            return Mono.error(ApiException.forbidden("Soundclash is disabled for this lounge"));
        }
        if (room.pendingCandidates().size() >= MAX_CANDIDATES) {
            return Mono.error(ApiException.conflict("soundclash_full", "The Soundclash stage already has four candidates"));
        }
        if (room.activeBattle() != null) {
            return Mono.error(ApiException.conflict("battle_open", "A Soundclash battle is already open"));
        }
        return trackService.requireTrack(trackId).map(track -> {
            if (room.currentTrack() != null && room.currentTrack().getId().equals(trackId)) {
                throw ApiException.conflict("already_playing", "The current track cannot enter the Soundclash");
            }
            room.lock().lock();
            try {
                room.addPendingCandidate(new RoomState.PendingCandidate(
                        track.getId(), user.id(), user.displayName(), System.currentTimeMillis(), track));
                room.bumpVersion();
                room.touch();
            } finally {
                room.lock().unlock();
            }
            eventLogService.append(room.loungeId(), user.id(), "soundclash_submit", Map.of("trackId", trackId));
            broadcastPending(room);
            return room.snapshot(user);
        });
    }

    public Mono<LoungeDtos.LoungeState> open(RoomState room, AuthUser user, AiDtos.SoundclashOpenRequest request) {
        requireControl(room, user);
        if (!room.lounge().isSoundclashEnabled()) {
            return Mono.error(ApiException.forbidden("Soundclash is disabled for this lounge"));
        }
        if (room.activeBattle() != null) {
            return Mono.error(ApiException.conflict("battle_open", "A Soundclash battle is already open"));
        }
        List<RoomState.PendingCandidate> pending = room.pendingCandidates();
        List<String> requestedIds = request == null || request.candidateTrackIds() == null
                ? List.of() : request.candidateTrackIds();
        Mono<List<RoomState.BattleCandidate>> candidatesMono;
        if (!requestedIds.isEmpty()) {
            Set<String> unique = new LinkedHashSet<>(requestedIds);
            if (unique.size() < 2 || unique.size() > MAX_CANDIDATES) {
                return Mono.error(ApiException.badRequest("invalid_candidates", "A battle needs 2 to 4 candidates"));
            }
            candidatesMono = Flux.fromIterable(unique)
                    .concatMap(trackService::requireTrack)
                    .map(track -> {
                        RoomState.PendingCandidate submitted = pending.stream()
                                .filter(candidate -> candidate.trackId().equals(track.getId()))
                                .findFirst().orElse(null);
                        return new RoomState.BattleCandidate(
                                track.getId(),
                                submitted == null ? user.id() : submitted.submittedByUserId(),
                                submitted == null ? user.displayName() : submitted.submittedByName(),
                                track);
                    })
                    .collectList();
        } else {
            if (pending.size() < 2) {
                return Mono.error(ApiException.badRequest("not_enough_candidates",
                        "Submit at least two tracks to the Soundclash stage first"));
            }
            candidatesMono = Mono.just(pending.stream()
                    .limit(MAX_CANDIDATES)
                    .map(candidate -> new RoomState.BattleCandidate(
                            candidate.trackId(), candidate.submittedByUserId(),
                            candidate.submittedByName(), candidate.track()))
                    .toList());
        }

        double duration = request == null || request.durationSeconds() == null ? 60.0 : request.durationSeconds();
        return candidatesMono.flatMap(candidates -> {
            long now = System.currentTimeMillis();
            long closesAt = now + (long) (duration * 1000);
            String battleId = "sc_" + shortId();
            SoundclashBattle battle = SoundclashBattle.builder()
                    .id(battleId)
                    .loungeId(room.loungeId())
                    .openedAt(now)
                    .closesAt(closesAt)
                    .status("open")
                    .openedByUserId(user.id())
                    .build();
            List<SoundclashCandidate> entities = candidates.stream()
                    .map(candidate -> SoundclashCandidate.builder()
                            .id("scc_" + shortId())
                            .battleId(battleId)
                            .trackId(candidate.trackId())
                            .submittedByUserId(candidate.submittedByUserId())
                            .voteCount(0)
                            .build())
                    .toList();
            return battleRepository.save(battle)
                    .then(candidateRepository.saveAll(entities).then())
                    .then(Mono.fromCallable(() -> {
                        room.lock().lock();
                        try {
                            room.setActiveBattle(new RoomState.ActiveBattle(battleId, now, closesAt, candidates));
                            room.removePendingCandidates(candidates.stream()
                                    .map(RoomState.BattleCandidate::trackId).toList());
                            room.bumpVersion();
                            room.touch();
                        } finally {
                            room.lock().unlock();
                        }
                        eventLogService.append(room.loungeId(), user.id(), "battle_opened", Map.of(
                                "battleId", battleId,
                                "candidateTrackIds", candidates.stream().map(RoomState.BattleCandidate::trackId).toList(),
                                "closesAt", closesAt
                        ));
                        broadcastOpen(room);
                        return room.snapshot(user);
                    }));
        });
    }

    public Mono<LoungeDtos.LoungeState> vote(RoomState room, AuthUser user, String candidateTrackId) {
        requireMember(room, user);
        RoomState.ActiveBattle battle = room.activeBattle();
        if (battle == null) {
            return Mono.error(ApiException.conflict("no_active_battle", "There is no open Soundclash battle"));
        }
        if (battle.closesAt() <= System.currentTimeMillis()) {
            return Mono.error(ApiException.conflict("battle_closed", "Voting for this battle has closed"));
        }
        boolean valid = battle.candidates().stream()
                .anyMatch(candidate -> candidate.trackId().equals(candidateTrackId));
        if (!valid) {
            return Mono.error(ApiException.badRequest("invalid_candidate", "That track is not in the active battle"));
        }
        battle.vote(user.id(), candidateTrackId);
        room.bumpVersion();
        room.touch();
        eventLogService.append(room.loungeId(), user.id(), "battle_vote", Map.of(
                "battleId", battle.battleId(),
                "candidateTrackId", candidateTrackId
        ));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("battleId", battle.battleId());
        payload.put("candidateTrackId", candidateTrackId);
        payload.put("tally", battle.tally());
        payload.put("totalVotes", battle.totalVotes());
        payload.put("voterId", user.id());
        room.broadcast("lounge.soundclash.vote", payload);
        return Mono.just(room.snapshot(user));
    }

    public Mono<LoungeDtos.LoungeState> resolve(RoomState room, AuthUser user, String winningTrackId) {
        requireControl(room, user);
        return resolveInternal(room, user, winningTrackId, false);
    }

    public Mono<LoungeDtos.LoungeState> autoResolve(RoomState room) {
        RoomState.ActiveBattle battle = room.activeBattle();
        if (battle == null || battle.closesAt() > System.currentTimeMillis()) {
            return Mono.empty();
        }
        return resolveInternal(room, null, null, true);
    }

    private Mono<LoungeDtos.LoungeState> resolveInternal(RoomState room, AuthUser user,
                                                         String requestedWinner, boolean automatic) {
        RoomState.ActiveBattle battle = room.activeBattle();
        if (battle == null) {
            return Mono.error(ApiException.conflict("no_active_battle", "There is no open Soundclash battle"));
        }
        String winningTrackId = requestedWinner;
        if (winningTrackId != null) {
            boolean valid = battle.candidates().stream()
                    .anyMatch(candidate -> candidate.trackId().equals(requestedWinner));
            if (!valid) {
                return Mono.error(ApiException.badRequest("invalid_candidate", "Winner must be a battle candidate"));
            }
        } else {
            winningTrackId = battle.winner().orElse(null);
        }
        if (winningTrackId == null) {
            return Mono.error(ApiException.badRequest("no_winner", "Could not determine a winning candidate"));
        }
        String finalWinnerId = winningTrackId;
        RoomState.BattleCandidate winner = battle.candidates().stream()
                .filter(candidate -> candidate.trackId().equals(finalWinnerId))
                .findFirst()
                .orElseThrow(() -> ApiException.badRequest("invalid_candidate", "Winner must be a battle candidate"));

        Map<String, Integer> tally = battle.tally();
        long now = System.currentTimeMillis();
        return battleRepository.findById(battle.battleId())
                .flatMap(entity -> {
                    entity.setStatus("resolved");
                    entity.setWinningTrackId(finalWinnerId);
                    entity.setResolvedAt(now);
                    return battleRepository.save(entity);
                })
                .then(updateCandidateCounts(battle, tally))
                .then(Mono.fromCallable(() -> {
                    room.lock().lock();
                    try {
                        spliceWinner(room, winner, now);
                        room.clearActiveBattle();
                        room.bumpVersion();
                        room.markQueueDirty();
                        room.touch();
                    } finally {
                        room.lock().unlock();
                    }
                    eventLogService.append(room.loungeId(), user == null ? null : user.id(), "battle_resolved", Map.of(
                            "battleId", battle.battleId(),
                            "winningTrackId", finalWinnerId,
                            "tally", tally,
                            "automatic", automatic
                    ));
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("battleId", battle.battleId());
                    payload.put("winningTrackId", finalWinnerId);
                    payload.put("winningTrackTitle", winner.track().getTitle());
                    payload.put("tally", tally);
                    payload.put("automatic", automatic);
                    room.broadcast("lounge.soundclash.resolved", payload);
                    chatService.postAnnouncement(room,
                            "Soundclash resolved — \"" + winner.track().getTitle() + "\" by "
                                    + winner.track().getArtist() + " takes the next slot with "
                                    + tally.getOrDefault(finalWinnerId, 0) + " vote(s).",
                            finalWinnerId, List.of());
                    queueService.broadcastQueue(room, "battle");
                    return room.snapshot(user);
                }))
                .flatMap(snapshot -> queueSnapshotService.persistNow(room).thenReturn(snapshot));
    }

    private Mono<Void> updateCandidateCounts(RoomState.ActiveBattle battle, Map<String, Integer> tally) {
        return candidateRepository.findByBattleId(battle.battleId())
                .flatMap(candidate -> {
                    candidate.setVoteCount(tally.getOrDefault(candidate.getTrackId(), 0));
                    return candidateRepository.save(candidate);
                })
                .then();
    }

    private void spliceWinner(RoomState room, RoomState.BattleCandidate winner, long now) {
        if (room.currentTrack() != null && room.currentTrack().getId().equals(winner.trackId())) {
            return;
        }
        List<RoomState.QueueItem> items = new ArrayList<>(room.queueUnsafe());
        RoomState.QueueItem existing = items.stream()
                .filter(item -> item.trackId().equals(winner.trackId()))
                .findFirst().orElse(null);
        if (existing != null) {
            items.remove(existing);
            items.add(0, existing);
        } else {
            items.add(0, new RoomState.QueueItem(
                    "qu_" + shortId(), winner.trackId(), 1000, 0,
                    winner.submittedByUserId(), winner.submittedByName(), now, winner.track()));
        }
        long position = 1000;
        List<RoomState.QueueItem> positioned = new ArrayList<>();
        for (RoomState.QueueItem item : items) {
            positioned.add(item.withPosition(position));
            position += 1000;
        }
        room.replaceQueue(positioned);
    }

    private void broadcastOpen(RoomState room) {
        RoomState.ActiveBattle battle = room.activeBattle();
        if (battle == null) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("battleId", battle.battleId());
        payload.put("candidateTrackIds", battle.candidates().stream()
                .map(RoomState.BattleCandidate::trackId).toList());
        payload.put("closesAt", battle.closesAt());
        payload.put("candidates", battle.candidates().stream().map(candidate -> Map.of(
                "trackId", candidate.trackId(),
                "title", candidate.track().getTitle(),
                "artist", candidate.track().getArtist()
        )).toList());
        room.broadcast("lounge.soundclash.open", payload);
    }

    private void broadcastPending(RoomState room) {
        room.broadcast("lounge.soundclash.pending", Map.of(
                "candidates", room.pendingCandidates().stream().map(candidate -> Map.of(
                        "trackId", candidate.trackId(),
                        "title", candidate.track().getTitle(),
                        "artist", candidate.track().getArtist(),
                        "submittedByName", candidate.submittedByName()
                )).toList()
        ));
    }

    private void requireMember(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !room.isMember(user.id())) {
            throw ApiException.forbidden("Join this lounge before using Soundclash");
        }
    }

    private void requireControl(RoomState room, AuthUser user) {
        if (!room.canControl(user)) {
            throw ApiException.forbidden("Only the Host or a Co-DJ can control Soundclash");
        }
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
