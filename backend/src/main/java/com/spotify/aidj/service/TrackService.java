package com.spotify.aidj.service;

import com.spotify.aidj.domain.Track;
import com.spotify.aidj.domain.TrackTimelineEvent;
import com.spotify.aidj.dto.TrackDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.TrackRepository;
import com.spotify.aidj.repository.TrackTimelineEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TrackService {

    private final TrackRepository trackRepository;
    private final TrackTimelineEventRepository timelineRepository;

    public Flux<TrackDtos.TrackSummary> list() {
        return trackRepository.findAllByOrderByCreatedAtAsc().map(this::toSummary);
    }

    public Mono<TrackDtos.TrackDetail> getDetail(String trackId) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track not found")))
                .flatMap(track -> timelineRepository.findByTrackIdOrderByTsSecondsAsc(trackId)
                        .map(this::toTimelineView)
                        .collectList()
                        .map(timeline -> toDetail(track, timeline)));
    }

    public Mono<TrackDtos.AcousticProfileResponse> acousticProfile(String trackId) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track not found")))
                .flatMap(track -> timelineRepository.findByTrackIdOrderByTsSecondsAsc(trackId)
                        .map(this::toTimelineView)
                        .collectList()
                        .map(timeline -> new TrackDtos.AcousticProfileResponse(
                                track.getId(), track.getTitle(), track.getArtist(),
                                new TrackDtos.AcousticProfile(track.getBpm(), track.getCamelotKey(),
                                        track.getEnergy(), track.getValence()),
                                timeline)));
    }

    public Mono<Track> requireTrack(String trackId) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track " + trackId + " not found")));
    }

    @Transactional
    public Mono<TrackDtos.TrackDetail> create(TrackDtos.TrackCreateRequest request) {
        return createInternal(request).flatMap(track -> getDetail(track.getId()));
    }

    private Mono<Track> createInternal(TrackDtos.TrackCreateRequest request) {
        String camelot = normalizeCamelot(request.camelotKey());
        Track track = Track.builder()
                .id("t_" + shortId())
                .title(InputSanitizer.plain(request.title(), 200))
                .artist(InputSanitizer.plain(request.artist(), 200))
                .durationSeconds(request.durationSeconds())
                .audioAssetUrl(request.audioAssetUrl())
                .bpm(request.bpm())
                .camelotKey(camelot)
                .energy(request.energy())
                .valence(request.valence())
                .genre(request.genre() == null ? null : InputSanitizer.plain(request.genre(), 80))
                .createdAt(System.currentTimeMillis())
                .build();
        return trackRepository.save(track)
                .flatMap(saved -> saveTimeline(saved.getId(), request.timeline())
                        .then(Mono.just(saved)));
    }

    @Transactional
    public Mono<TrackDtos.TrackDetail> update(String trackId, TrackDtos.TrackUpdateRequest request) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track not found")))
                .flatMap(track -> {
                    track.setTitle(InputSanitizer.plain(request.title(), 200));
                    track.setArtist(InputSanitizer.plain(request.artist(), 200));
                    track.setDurationSeconds(request.durationSeconds());
                    track.setAudioAssetUrl(request.audioAssetUrl());
                    track.setBpm(request.bpm());
                    track.setCamelotKey(normalizeCamelot(request.camelotKey()));
                    track.setEnergy(request.energy());
                    track.setValence(request.valence());
                    track.setGenre(request.genre() == null ? null : InputSanitizer.plain(request.genre(), 80));
                    return trackRepository.save(track)
                            .flatMap(saved -> timelineRepository.deleteByTrackId(trackId)
                                    .then(saveTimeline(trackId, request.timeline()).then())
                                    .then(getDetail(trackId)));
                });
    }

    @Transactional
    public Mono<Void> delete(String trackId) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track not found")))
                .flatMap(track -> timelineRepository.deleteByTrackId(trackId)
                        .then(trackRepository.delete(track)))
                .onErrorMap(DataIntegrityViolationException.class,
                        ex -> ApiException.conflict("track_in_use",
                                "Track is referenced by a lounge, queue, or battle and cannot be deleted"));
    }

    public Flux<TrackTimelineEvent> timeline(String trackId) {
        return timelineRepository.findByTrackIdOrderByTsSecondsAsc(trackId);
    }

    @Transactional
    public Mono<Void> updateAudioAsset(String trackId, String audioAssetUrl) {
        return trackRepository.findById(trackId)
                .switchIfEmpty(Mono.error(ApiException.notFound("track_not_found", "Track not found")))
                .flatMap(track -> {
                    track.setAudioAssetUrl(audioAssetUrl);
                    return trackRepository.save(track);
                })
                .then();
    }

    private Flux<TrackTimelineEvent> saveTimeline(String trackId, List<TrackDtos.TimelineInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return Flux.empty();
        }
        return timelineRepository.saveAll(inputs.stream()
                .map(input -> TrackTimelineEvent.builder()
                        .id("evt_" + shortId())
                        .trackId(trackId)
                        .tsSeconds(input.ts())
                        .eventType(input.type())
                        .textContent(InputSanitizer.plain(input.text(), 1000))
                        .sourceRef(input.sourceRef() == null || input.sourceRef().isBlank()
                                ? "src_" + shortId() : InputSanitizer.plain(input.sourceRef(), 120))
                        .build())
                .toList());
    }

    public TrackDtos.TrackSummary toSummary(Track track) {
        return new TrackDtos.TrackSummary(
                track.getId(), track.getTitle(), track.getArtist(), track.getDurationSeconds(),
                track.getAudioAssetUrl(), track.getGenre(),
                new TrackDtos.AcousticProfile(track.getBpm(), track.getCamelotKey(),
                        track.getEnergy(), track.getValence()));
    }

    public TrackDtos.TrackDetail toDetail(Track track, List<TrackDtos.TimelineEventView> timeline) {
        return new TrackDtos.TrackDetail(
                track.getId(), track.getTitle(), track.getArtist(), track.getDurationSeconds(),
                track.getAudioAssetUrl(), track.getGenre(),
                new TrackDtos.AcousticProfile(track.getBpm(), track.getCamelotKey(),
                        track.getEnergy(), track.getValence()),
                timeline, track.getCreatedAt());
    }

    public TrackDtos.TimelineEventView toTimelineView(TrackTimelineEvent event) {
        return new TrackDtos.TimelineEventView(
                event.getId(), event.getTsSeconds(), event.getEventType(),
                event.getTextContent(), event.getSourceRef());
    }

    public String normalizeCamelot(String value) {
        return CamelotKey.parse(value).code().toUpperCase(Locale.ROOT);
    }

    public static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
