package com.spotify.aidj.service;

import com.spotify.aidj.domain.Track;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.TrackRepository;
import com.spotify.aidj.room.RoomState;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AiDjService {

    private final TrackService trackService;
    private final TrackRepository trackRepository;
    private final AcousticMatcher acousticMatcher;
    private final RagService ragService;

    public Mono<AiDtos.SegueResponse> decide(RoomState room, String currentTrackId,
                                             List<String> candidateTrackIds,
                                             Double sentimentOverride) {
        return resolveCurrent(room, currentTrackId)
                .flatMap(current -> resolveCandidates(room, candidateTrackIds)
                        .flatMap(candidates -> decideInternal(room, current, candidates, sentimentOverride))
                        .map(this::toResponse));
    }

    public Mono<SegueDecision> selectForPlayback(RoomState room) {
        Track current = room.currentTrack();
        if (current == null) {
            return Mono.error(ApiException.badRequest("no_current_track", "No track is currently playing"));
        }
        List<Track> queueTracks = room.queue().stream().map(RoomState.QueueItem::track).toList();
        double sentiment = room.sentiment().snapshot(System.currentTimeMillis()).score();
        List<AcousticMatcher.ScoredCandidate> queueRanked = acousticMatcher.rank(
                current, queueTracks, sentiment, room.recentTrackIds(),
                room.lounge().getBpmTolerancePct());
        if (!queueRanked.isEmpty()) {
            return buildDecision(room, current, queueRanked.get(0), sentiment, false);
        }
        return trackRepository.findAllByOrderByCreatedAtAsc()
                .filter(track -> !track.getId().equals(current.getId()))
                .filter(track -> queueTracks.stream().noneMatch(queued -> queued.getId().equals(track.getId())))
                .collectList()
                .flatMap(catalog -> {
                    List<AcousticMatcher.ScoredCandidate> ranked = acousticMatcher.rank(
                            current, catalog, sentiment, room.recentTrackIds(),
                            room.lounge().getBpmTolerancePct());
                    if (ranked.isEmpty()) {
                        return Mono.error(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                                "no_valid_segue",
                                "No BPM- and Camelot-compatible segue is available in the queue or catalog"));
                    }
                    return buildDecision(room, current, ranked.get(0), sentiment, true);
                });
    }

    public Mono<AiDtos.AskResponse> ask(RoomState room, String question, String trackId) {
        Mono<Track> trackMono = trackId == null || trackId.isBlank()
                ? Mono.justOrEmpty(room.currentTrack())
                : trackService.requireTrack(trackId);
        return trackMono.switchIfEmpty(Mono.error(ApiException.badRequest("no_track", "No track is available to discuss")))
                .flatMap(track -> ragService.answer(track, question));
    }

    private Mono<SegueDecision> decideInternal(RoomState room, Track current, List<Track> candidates,
                                               Double sentimentOverride) {
        double sentiment = sentimentOverride != null
                ? sentimentOverride
                : room.sentiment().snapshot(System.currentTimeMillis()).score();
        List<AcousticMatcher.ScoredCandidate> ranked = acousticMatcher.rank(
                current, candidates, sentiment, room.recentTrackIds(),
                room.lounge().getBpmTolerancePct());
        if (ranked.isEmpty()) {
            return Mono.error(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "no_valid_segue",
                    "None of the supplied candidates satisfy the BPM and Camelot compatibility rules"));
        }
        return buildDecision(room, current, ranked.get(0), sentiment, false);
    }

    private Mono<SegueDecision> buildDecision(RoomState room, Track current,
                                              AcousticMatcher.ScoredCandidate scored,
                                              double sentiment, boolean fromCatalog) {
        AiDtos.MatchReason reason = toMatchReason(scored);
        return ragService.transition(current, scored.track(), reason, sentiment, room.lounge().getVibeProfile())
                .map(script -> new SegueDecision(current, scored.track(), reason, script, sentiment, fromCatalog));
    }

    private Mono<Track> resolveCurrent(RoomState room, String currentTrackId) {
        if (currentTrackId != null && room.currentTrack() != null
                && currentTrackId.equals(room.currentTrack().getId())) {
            return Mono.just(room.currentTrack());
        }
        return trackService.requireTrack(currentTrackId);
    }

    private Mono<List<Track>> resolveCandidates(RoomState room, List<String> candidateTrackIds) {
        if (candidateTrackIds != null && !candidateTrackIds.isEmpty()) {
            Set<String> unique = new LinkedHashSet<>(candidateTrackIds);
            return Flux.fromIterable(unique)
                    .concatMap(trackService::requireTrack)
                    .collectList();
        }
        List<Track> candidates = new ArrayList<>(room.queue().stream().map(RoomState.QueueItem::track).toList());
        if (!candidates.isEmpty()) {
            return Mono.just(candidates);
        }
        return trackRepository.findAllByOrderByCreatedAtAsc().collectList();
    }

    private AiDtos.MatchReason toMatchReason(AcousticMatcher.ScoredCandidate scored) {
        return new AiDtos.MatchReason(
                scored.bpmDeltaPct(),
                scored.camelotRelation(),
                scored.tempoRelation(),
                scored.energyFit(),
                scored.harmonicScore(),
                scored.recencyScore(),
                scored.totalScore(),
                scored.targetEnergy()
        );
    }

    public AiDtos.SegueResponse toResponse(SegueDecision decision) {
        return new AiDtos.SegueResponse(
                decision.selected().getId(),
                decision.reason(),
                decision.script().text(),
                decision.script().sourceEvents(),
                Instant.now().toString()
        );
    }

    public record SegueDecision(Track current, Track selected, AiDtos.MatchReason reason,
                                RagService.TransitionScript script, double sentiment,
                                boolean fromCatalog) {
    }
}
