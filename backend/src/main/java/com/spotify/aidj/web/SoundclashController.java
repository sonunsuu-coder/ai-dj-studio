package com.spotify.aidj.web;

import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.security.CurrentUser;
import com.spotify.aidj.service.LoungeService;
import com.spotify.aidj.service.SoundclashService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/lounges/{loungeId}/soundclash")
@RequiredArgsConstructor
public class SoundclashController {

    private final LoungeService loungeService;
    private final SoundclashService soundclashService;
    private final CurrentUser currentUser;

    @GetMapping
    public Mono<LoungeDtos.SoundclashView> current(@PathVariable String loungeId) {
        return currentUser.require()
                .flatMap(user -> loungeService.getState(user, loungeId))
                .mapNotNull(LoungeDtos.LoungeState::soundclash);
    }

    @PostMapping("/candidates")
    public Mono<LoungeDtos.LoungeState> submit(@PathVariable String loungeId,
                                               @Valid @RequestBody LoungeDtos.AddTrackRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> soundclashService.submitCandidate(room, user, request.trackId())));
    }

    @PostMapping("/open")
    public Mono<LoungeDtos.LoungeState> open(@PathVariable String loungeId,
                                             @Valid @RequestBody AiDtos.SoundclashOpenRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> soundclashService.open(room, user, request)));
    }

    @PostMapping("/vote")
    public Mono<LoungeDtos.LoungeState> vote(@PathVariable String loungeId,
                                             @Valid @RequestBody AiDtos.SoundclashVoteRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> soundclashService.vote(room, user, request.candidateTrackId())));
    }

    @PostMapping("/resolve")
    public Mono<LoungeDtos.LoungeState> resolve(@PathVariable String loungeId,
                                                @RequestBody AiDtos.SoundclashResolveRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> soundclashService.resolve(room, user, request.winningTrackId())));
    }
}
