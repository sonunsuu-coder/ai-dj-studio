package com.spotify.aidj.web;

import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.CurrentUser;
import com.spotify.aidj.service.AiDjService;
import com.spotify.aidj.service.ChatService;
import com.spotify.aidj.service.LoungeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/lounges/{loungeId}/ai")
@RequiredArgsConstructor
public class AiController {

    private final LoungeService loungeService;
    private final AiDjService aiDjService;
    private final ChatService chatService;
    private final CurrentUser currentUser;

    @PostMapping("/segue")
    public Mono<AiDtos.SegueResponse> segue(@PathVariable String loungeId,
                                            @Valid @RequestBody AiDtos.SegueRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> {
                            requireMember(room, user);
                            return aiDjService.decide(room, request.currentTrackId(),
                                    request.candidateTrackIds(), request.currentSentimentScore());
                        }));
    }

    @PostMapping("/ask")
    public Mono<AiDtos.AskResponse> ask(@PathVariable String loungeId,
                                        @Valid @RequestBody AiDtos.AskRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> {
                            requireMember(room, user);
                            return aiDjService.ask(room, request.question(), request.trackId())
                                    .doOnNext(answer -> chatService.postAiAnswer(room, request.question(), answer));
                        }));
    }

    private void requireMember(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !room.isMember(user.id())) {
            throw ApiException.forbidden("Join this lounge to use the AI DJ");
        }
    }
}
