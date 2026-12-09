package com.spotify.aidj.web;

import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.security.CurrentUser;
import com.spotify.aidj.service.LoungeService;
import com.spotify.aidj.service.QueueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/lounges/{loungeId}")
@RequiredArgsConstructor
public class QueueController {

    private final LoungeService loungeService;
    private final QueueService queueService;
    private final CurrentUser currentUser;

    @GetMapping("/queue")
    public Mono<Map<String, Object>> queue(@PathVariable String loungeId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getState(user, loungeId))
                .map(state -> {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("queue", state.queue());
                    payload.put("nowPlaying", state.nowPlaying());
                    payload.put("version", state.version());
                    payload.put("serverTime", state.serverTime());
                    return payload;
                });
    }

    @PostMapping("/queue")
    public Mono<LoungeDtos.LoungeState> add(@PathVariable String loungeId,
                                            @Valid @RequestBody LoungeDtos.AddTrackRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> queueService.addTrack(room, user, request.trackId())));
    }

    @PostMapping("/queue/{trackId}/vote")
    public Mono<LoungeDtos.LoungeState> vote(@PathVariable String loungeId,
                                             @PathVariable String trackId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .map(room -> queueService.vote(room, user, trackId)));
    }

    @PostMapping("/queue/{trackId}/promote")
    public Mono<LoungeDtos.LoungeState> promote(@PathVariable String loungeId,
                                                @PathVariable String trackId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .map(room -> queueService.promote(room, user, trackId)));
    }

    @DeleteMapping("/queue/{trackId}")
    public Mono<LoungeDtos.LoungeState> remove(@PathVariable String loungeId,
                                               @PathVariable String trackId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .map(room -> queueService.remove(room, user, trackId)));
    }

    @PostMapping("/playback/advance")
    public Mono<AiDtos.SegueResponse> advance(@PathVariable String loungeId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> queueService.advance(room, user, false)));
    }
}
