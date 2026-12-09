package com.spotify.aidj.web;

import com.spotify.aidj.dto.TrackDtos;
import com.spotify.aidj.service.TrackService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/tracks")
@RequiredArgsConstructor
public class TrackController {

    private final TrackService trackService;

    @GetMapping
    public Flux<TrackDtos.TrackSummary> list() {
        return trackService.list();
    }

    @GetMapping("/{trackId}")
    public Mono<TrackDtos.TrackDetail> detail(@PathVariable String trackId) {
        return trackService.getDetail(trackId);
    }

    @GetMapping("/{trackId}/acoustic")
    public Mono<TrackDtos.AcousticProfileResponse> acoustic(@PathVariable String trackId) {
        return trackService.acousticProfile(trackId);
    }

    @GetMapping("/{trackId}/timeline")
    public Flux<TrackDtos.TimelineEventView> timeline(@PathVariable String trackId) {
        return trackService.timeline(trackId).map(trackService::toTimelineView);
    }
}
