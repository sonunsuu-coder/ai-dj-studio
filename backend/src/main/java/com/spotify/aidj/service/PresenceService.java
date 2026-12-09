package com.spotify.aidj.service;

import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.LoungeMember;
import com.spotify.aidj.domain.User;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.repository.LoungeMemberRepository;
import com.spotify.aidj.repository.UserRepository;
import com.spotify.aidj.room.LoungeStatus;
import com.spotify.aidj.room.RoomClient;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.Roles;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class PresenceService {

    private final DjLoungeRepository loungeRepository;
    private final LoungeMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final EventLogService eventLogService;

    public Mono<Void> connect(RoomState room, RoomClient client) {
        if (LoungeStatus.ENDED.equals(room.lounge().getStatus())) {
            return Mono.error(ApiException.conflict("lounge_ended", "This lounge has ended"));
        }
        if (room.isRemoved(client.userId())) {
            return Mono.error(ApiException.forbidden("You were removed from this lounge"));
        }
        boolean alreadyPresent = room.presentUserIds().contains(client.userId());
        if (!alreadyPresent && room.participantCount() >= room.lounge().getMaxParticipants()) {
            return Mono.error(ApiException.conflict("lounge_full", "Lounge is at capacity"));
        }

        RoomState.PresenceChange change = room.addClient(client);
        if (change.joined()) {
            room.broadcast("lounge.presence.update", Map.of(
                    "participantId", client.userId(),
                    "displayName", client.displayName(),
                    "action", "joined",
                    "participantCount", change.participantCount(),
                    "participant", change.participant()
            ));
            eventLogService.append(room.loungeId(), client.userId(), "presence_join",
                    Map.of("participantCount", change.participantCount()));
        }

        Mono<Void> peakUpdate = Mono.empty();
        if (change.participantCount() > room.lounge().getPeakParticipants()) {
            DjLounge lounge = room.lounge();
            lounge.setPeakParticipants(change.participantCount());
            peakUpdate = loungeRepository.save(lounge).then();
        }

        Mono<Void> hostReconnect = Mono.empty();
        if (client.userId().equals(room.lounge().getHostUserId()) && room.hostDisconnected()) {
            DjLounge lounge = room.lounge();
            lounge.setHostDisconnected(false);
            room.setHostDisconnected(false);
            hostReconnect = loungeRepository.save(lounge)
                    .doOnNext(saved -> {
                        room.setLounge(saved);
                        room.broadcast("lounge.host.reconnected", Map.of(
                                "hostUserId", client.userId(),
                                "hostDisplayName", client.displayName()
                        ));
                    })
                    .then();
        }
        return Mono.when(peakUpdate, hostReconnect);
    }

    public Mono<Void> disconnect(RoomState room, String connectionId) {
        Optional<RoomState.PresenceChange> change = room.removeClient(connectionId);
        if (change.isEmpty()) {
            return Mono.empty();
        }
        RoomState.PresenceChange presence = change.get();
        room.broadcast("lounge.presence.update", Map.of(
                "participantId", presence.participant().userId(),
                "displayName", presence.participant().displayName(),
                "action", "left",
                "participantCount", presence.participantCount()
        ));
        eventLogService.append(room.loungeId(), presence.participant().userId(), "presence_leave",
                Map.of("participantCount", presence.participantCount()));

        if (LoungeStatus.ENDED.equals(room.lounge().getStatus())) {
            return Mono.empty();
        }
        if (!presence.participant().userId().equals(room.lounge().getHostUserId())) {
            return Mono.empty();
        }

        Map<String, Long> joinedAt = new HashMap<>();
        for (String userId : room.memberRoles().keySet()) {
            joinedAt.put(userId, room.memberJoinedAt(userId));
        }
        HostFailoverPolicy.Decision decision = HostFailoverPolicy.decide(
                presence.participant().userId(), room.memberRoles(), joinedAt, room.presentUserIds());
        if (decision.newHostUserId() != null) {
            return promoteCoDj(room, decision.newHostUserId());
        }
        DjLounge lounge = room.lounge();
        lounge.setHostDisconnected(true);
        room.setHostDisconnected(true);
        return loungeRepository.save(lounge)
                .doOnNext(saved -> {
                    room.setLounge(saved);
                    room.broadcast("lounge.host.disconnected", Map.of(
                            "hostUserId", saved.getHostUserId(),
                            "message", "Host disconnected. Host-only queue mutations are frozen until reconnection."
                    ));
                    eventLogService.append(room.loungeId(), saved.getHostUserId(), "host_disconnected", Map.of());
                })
                .then();
    }

    public void updateLatency(RoomState room, String userId, long latencyMs) {
        room.updateLatency(userId, latencyMs);
    }

    private Mono<Void> promoteCoDj(RoomState room, String newHostUserId) {
        String oldHostUserId = room.lounge().getHostUserId();
        DjLounge lounge = room.lounge();
        lounge.setHostUserId(newHostUserId);
        lounge.setHostDisconnected(false);
        return userRepository.findById(newHostUserId)
                .flatMap(newHost -> {
                    Mono<LoungeMember> newHostMember = memberRepository
                            .findByLoungeIdAndUserId(room.loungeId(), newHostUserId)
                            .flatMap(member -> {
                                member.setRole(Roles.HOST);
                                return memberRepository.save(member);
                            });
                    Mono<LoungeMember> oldHostMember = memberRepository
                            .findByLoungeIdAndUserId(room.loungeId(), oldHostUserId)
                            .flatMap(member -> {
                                member.setRole(Roles.CO_DJ);
                                return memberRepository.save(member);
                            });
                    return newHostMember
                            .then(oldHostMember)
                            .then(loungeRepository.save(lounge))
                            .doOnNext(saved -> {
                                room.setLounge(saved);
                                room.setHostDisplayName(newHost.getDisplayName());
                                room.setMemberRole(newHostUserId, Roles.HOST);
                                room.setMemberRole(oldHostUserId, Roles.CO_DJ);
                                room.setHostDisconnected(false);
                                room.bumpVersion();
                                room.broadcast("lounge.host.transferred", Map.of(
                                        "previousHostUserId", oldHostUserId,
                                        "newHostUserId", newHostUserId,
                                        "newHostDisplayName", newHost.getDisplayName(),
                                        "reason", "host_disconnected_failover"
                                ));
                                eventLogService.append(room.loungeId(), oldHostUserId, "host_transferred",
                                        Map.of("previousHostUserId", oldHostUserId,
                                                "newHostUserId", newHostUserId,
                                                "reason", "host_disconnected_failover"));
                            })
                            .then();
                })
                .switchIfEmpty(Mono.fromRunnable(() -> log.warn("Co-DJ {} vanished during failover", newHostUserId)).then());
    }
}
