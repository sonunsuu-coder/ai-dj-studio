package com.spotify.aidj.web;

import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.CurrentUser;
import com.spotify.aidj.service.ChatService;
import com.spotify.aidj.service.LoungeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/lounges")
@RequiredArgsConstructor
public class LoungeController {

    private final LoungeService loungeService;
    private final ChatService chatService;
    private final CurrentUser currentUser;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<LoungeDtos.CreateLoungeResponse> create(
            @Valid @RequestBody LoungeDtos.CreateLoungeRequest request) {
        return currentUser.require().flatMap(user -> loungeService.create(user, request));
    }

    @PostMapping("/join")
    public Mono<LoungeDtos.LoungeState> join(@Valid @RequestBody LoungeDtos.JoinLoungeRequest request) {
        return currentUser.require().flatMap(user -> loungeService.join(user, request.inviteCode()));
    }

    @GetMapping("/invites/{inviteCode}")
    public Mono<LoungeDtos.LoungeSummary> byInviteCode(@PathVariable String inviteCode) {
        return loungeService.getByInviteCode(inviteCode);
    }

    @GetMapping("/{loungeId}")
    public Mono<LoungeDtos.LoungeState> state(@PathVariable String loungeId) {
        return currentUser.require().flatMap(user -> loungeService.getState(user, loungeId));
    }

    @PostMapping("/{loungeId}/start")
    public Mono<LoungeDtos.LoungeState> start(@PathVariable String loungeId) {
        return currentUser.require().flatMap(user -> loungeService.start(user, loungeId));
    }

    @PostMapping("/{loungeId}/end")
    public Mono<LoungeDtos.LoungeState> end(@PathVariable String loungeId) {
        return currentUser.require().flatMap(user -> loungeService.end(user, loungeId));
    }

    @PatchMapping("/{loungeId}/lock")
    public Mono<LoungeDtos.LoungeState> lock(@PathVariable String loungeId,
                                             @RequestBody LoungeDtos.LockRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.setLocked(user, loungeId, request.locked()));
    }

    @PatchMapping("/{loungeId}/roles")
    public Mono<LoungeDtos.LoungeState> roles(@PathVariable String loungeId,
                                              @Valid @RequestBody LoungeDtos.RoleChangeRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.changeRole(user, loungeId, request.userId(), request.role()));
    }

    @PostMapping("/{loungeId}/transfer-host")
    public Mono<LoungeDtos.LoungeState> transferHost(@PathVariable String loungeId,
                                                     @Valid @RequestBody LoungeDtos.TransferHostRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.transferHost(user, loungeId, request.userId()));
    }

    @PatchMapping("/{loungeId}/moderation/mute")
    public Mono<LoungeDtos.LoungeState> mute(@PathVariable String loungeId,
                                             @Valid @RequestBody LoungeDtos.MuteRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.mute(user, loungeId, request.userId(), request.muted()));
    }

    @PostMapping("/{loungeId}/moderation/remove")
    public Mono<LoungeDtos.LoungeState> remove(@PathVariable String loungeId,
                                               @Valid @RequestBody LoungeDtos.RemoveParticipantRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.removeParticipant(user, loungeId, request.userId()));
    }

    @GetMapping("/{loungeId}/chat")
    public Mono<List<LoungeDtos.ChatMessageView>> chatHistory(
            @PathVariable String loungeId,
            @RequestParam(defaultValue = "50") int limit) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> {
                            requireMember(room, user);
                            return chatService.history(room, limit);
                        }));
    }

    @PostMapping("/{loungeId}/chat")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<LoungeDtos.ChatMessageView> sendChat(@PathVariable String loungeId,
                                                     @Valid @RequestBody LoungeDtos.ChatSendRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .map(room -> chatService.sendMessage(room, user, request.body())));
    }

    @PostMapping("/{loungeId}/chat/reactions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> react(@PathVariable String loungeId,
                            @Valid @RequestBody LoungeDtos.ChatReactionRequest request) {
        return currentUser.require()
                .flatMap(user -> loungeService.getOrLoadRoom(loungeId)
                        .flatMap(room -> chatService.react(room, user, request.messageId(), request.emoji())));
    }

    private void requireMember(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !room.isMember(user.id())) {
            throw ApiException.forbidden("Join this lounge to read its chat");
        }
    }
}
