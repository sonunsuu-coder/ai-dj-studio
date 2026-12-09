package com.spotify.aidj.service;

import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.LoungeMember;
import com.spotify.aidj.domain.QueueEntry;
import com.spotify.aidj.domain.SoundclashBattle;
import com.spotify.aidj.domain.SoundclashCandidate;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.domain.User;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.repository.DjLoungeRepository;
import com.spotify.aidj.repository.LoungeMemberRepository;
import com.spotify.aidj.repository.QueueEntryRepository;
import com.spotify.aidj.repository.SoundclashBattleRepository;
import com.spotify.aidj.repository.SoundclashCandidateRepository;
import com.spotify.aidj.repository.TrackRepository;
import com.spotify.aidj.repository.UserRepository;
import com.spotify.aidj.room.LoungeStatus;
import com.spotify.aidj.room.RoomRegistry;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.Roles;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LoungeService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DjLoungeRepository loungeRepository;
    private final LoungeMemberRepository memberRepository;
    private final QueueEntryRepository queueEntryRepository;
    private final SoundclashBattleRepository battleRepository;
    private final SoundclashCandidateRepository candidateRepository;
    private final TrackRepository trackRepository;
    private final UserRepository userRepository;
    private final TrackService trackService;
    private final AcousticMatcher acousticMatcher;
    private final RoomRegistry roomRegistry;
    private final QueueSnapshotService queueSnapshotService;
    private final PersistenceBuffer persistenceBuffer;
    private final InteractionService interactionService;
    private final EventLogService eventLogService;

    @Transactional
    public Mono<LoungeDtos.CreateLoungeResponse> create(AuthUser host, LoungeDtos.CreateLoungeRequest request) {
        return trackService.requireTrack(request.seedTrackId())
                .flatMap(seed -> uniqueInviteCode().flatMap(code -> {
                    long now = System.currentTimeMillis();
                    DjLounge lounge = DjLounge.builder()
                            .id("lg_" + shortId())
                            .hostUserId(host.id())
                            .inviteCode(code)
                            .vibeProfile(InputSanitizer.plain(request.vibeProfile(), 80))
                            .currentTrackId(seed.getId())
                            .currentTrackStartedAt(0)
                            .status(LoungeStatus.SCHEDULED)
                            .bpmTolerancePct(request.bpmTolerancePct() == null ? 8.0 : request.bpmTolerancePct())
                            .soundclashEnabled(request.soundclashEnabled() == null || request.soundclashEnabled())
                            .aiVerbosity(request.aiVerbosity() == null ? "normal" : request.aiVerbosity())
                            .maxParticipants(request.maxParticipants() == null ? 50 : request.maxParticipants())
                            .peakParticipants(0)
                            .locked(false)
                            .autoDj(true)
                            .hostDisconnected(false)
                            .createdAt(now)
                            .build();
                    LoungeMember hostMember = LoungeMember.builder()
                            .id("lm_" + shortId())
                            .loungeId(lounge.getId())
                            .userId(host.id())
                            .role(Roles.HOST)
                            .active(true)
                            .joinedAt(now)
                            .build();
                    return loungeRepository.save(lounge)
                            .flatMap(saved -> memberRepository.save(hostMember)
                                    .then(initialQueue(saved, seed, host, now))
                                    .map(queue -> {
                                        RoomState room = new RoomState(saved, seed, queue,
                                                Map.of(host.id(), Roles.HOST),
                                                Map.of(host.id(), now),
                                                host.displayName());
                                        roomRegistry.put(room);
                                        eventLogService.append(saved.getId(), host.id(), "lounge_created",
                                                Map.of("seedTrackId", seed.getId(), "vibe", saved.getVibeProfile()));
                                        return new LoungeDtos.CreateLoungeResponse(
                                                saved.getId(), saved.getInviteCode(), saved.getStatus(),
                                                saved.getHostUserId(), saved.getCreatedAt());
                                    }));
                }));
    }

    public Mono<LoungeDtos.LoungeState> join(AuthUser user, String inviteCode) {
        String code = inviteCode == null ? "" : inviteCode.trim().toUpperCase(Locale.ROOT);
        return loungeRepository.findByInviteCode(code)
                .switchIfEmpty(Mono.error(ApiException.notFound("lounge_not_found", "No lounge matches that invite code")))
                .flatMap(lounge -> {
                    if (LoungeStatus.ENDED.equals(lounge.getStatus())) {
                        return Mono.error(ApiException.conflict("lounge_ended", "This lounge has ended"));
                    }
                    boolean isHost = user.id().equals(lounge.getHostUserId());
                    return memberRepository.findByLoungeIdAndUserId(lounge.getId(), user.id())
                            .flatMap(existing -> {
                                if (existing.isActive()) {
                                    return Mono.just(existing);
                                }
                                existing.setActive(true);
                                existing.setLeftAt(null);
                                return memberRepository.save(existing);
                            })
                            .switchIfEmpty(Mono.defer(() -> {
                                if (lounge.isLocked() && !isHost && !user.isAdmin()) {
                                    return Mono.error(ApiException.forbidden("This lounge is locked"));
                                }
                                return memberRepository.findByLoungeIdAndActiveTrue(lounge.getId()).count()
                                        .flatMap(count -> {
                                            if (count >= lounge.getMaxParticipants() && !isHost && !user.isAdmin()) {
                                                return Mono.error(ApiException.conflict("lounge_full", "Lounge is at capacity"));
                                            }
                                            return memberRepository.save(LoungeMember.builder()
                                                    .id("lm_" + shortId())
                                                    .loungeId(lounge.getId())
                                                    .userId(user.id())
                                                    .role(isHost ? Roles.HOST : Roles.LISTENER)
                                                    .active(true)
                                                    .joinedAt(System.currentTimeMillis())
                                                    .build());
                                        });
                            }))
                            .flatMap(member -> getOrLoadRoom(lounge)
                                    .doOnNext(room -> {
                                        room.setMemberRole(user.id(), member.getRole());
                                        room.setMemberJoinedAt(user.id(), member.getJoinedAt());
                                        room.touch();
                                    })
                                    .map(room -> room.snapshot(user)));
                });
    }

    public Mono<LoungeDtos.LoungeState> getState(AuthUser user, String loungeId) {
        return getOrLoadRoom(loungeId)
                .flatMap(room -> {
                    if (!user.isAdmin() && !room.isMember(user.id())) {
                        return Mono.error(ApiException.forbidden("Join this lounge to view its state"));
                    }
                    return Mono.just(room.snapshot(user));
                });
    }

    public Mono<LoungeDtos.LoungeSummary> getByInviteCode(String inviteCode) {
        String code = inviteCode == null ? "" : inviteCode.trim().toUpperCase(Locale.ROOT);
        return loungeRepository.findByInviteCode(code)
                .switchIfEmpty(Mono.error(ApiException.notFound("lounge_not_found", "No lounge matches that invite code")))
                .flatMap(this::toSummary);
    }

    public Mono<LoungeDtos.LoungeSummary> toSummary(DjLounge lounge) {
        Optional<RoomState> room = roomRegistry.find(lounge.getId());
        if (room.isPresent()) {
            return Mono.just(room.get().summary(System.currentTimeMillis()));
        }
        Mono<String> hostName = userRepository.findById(lounge.getHostUserId())
                .map(User::getDisplayName)
                .defaultIfEmpty("Host");
        Mono<String> trackTitle = lounge.getCurrentTrackId() == null
                ? Mono.just("")
                : trackRepository.findById(lounge.getCurrentTrackId())
                .map(Track::getTitle)
                .defaultIfEmpty("");
        Mono<Long> memberCount = memberRepository.findByLoungeIdAndActiveTrue(lounge.getId()).count();
        return Mono.zip(hostName, trackTitle, memberCount)
                .map(tuple -> new LoungeDtos.LoungeSummary(
                        lounge.getId(), lounge.getHostUserId(), tuple.getT1(), lounge.getInviteCode(),
                        lounge.getVibeProfile(), lounge.getStatus(), lounge.getCurrentTrackId(),
                        tuple.getT2().isBlank() ? null : tuple.getT2(), lounge.getMaxParticipants(),
                        tuple.getT3().intValue(), lounge.getCreatedAt(), lounge.getEndedAt(),
                        lounge.isSoundclashEnabled(), lounge.getBpmTolerancePct(), lounge.getAiVerbosity(),
                        lounge.isLocked(), lounge.isAutoDj(), lounge.isHostDisconnected()));
    }

    public Mono<LoungeDtos.LoungeState> start(AuthUser user, String loungeId) {
        return getOrLoadRoom(loungeId)
                .flatMap(room -> {
                    requireControl(room, user);
                    DjLounge lounge = room.lounge();
                    if (LoungeStatus.ENDED.equals(lounge.getStatus())) {
                        return Mono.error(ApiException.conflict("lounge_ended", "This lounge has ended"));
                    }
                    if (!LoungeStatus.LIVE.equals(lounge.getStatus())) {
                        lounge.setStatus(LoungeStatus.LIVE);
                        lounge.setCurrentTrackStartedAt(System.currentTimeMillis());
                    }
                    return loungeRepository.save(lounge)
                            .flatMap(saved -> {
                                room.lock().lock();
                                try {
                                    room.setLounge(saved);
                                    room.setCurrentTrack(room.currentTrack(), saved.getCurrentTrackStartedAt());
                                    room.bumpVersion();
                                } finally {
                                    room.lock().unlock();
                                }
                                LoungeDtos.LoungeState snapshot = room.snapshot(user);
                                room.broadcast("lounge.playback.started", Map.of(
                                        "trackId", saved.getCurrentTrackId() == null ? "" : saved.getCurrentTrackId(),
                                        "startedAt", saved.getCurrentTrackStartedAt(),
                                        "status", saved.getStatus()
                                ));
                                room.broadcast("lounge.queue.update", Map.of(
                                        "queue", snapshot.queue(),
                                        "nowPlaying", snapshot.nowPlaying() == null ? Map.of() : snapshot.nowPlaying(),
                                        "reason", "start"
                                ));
                                eventLogService.append(loungeId, user.id(), "lounge_started", Map.of());
                                return Mono.just(snapshot);
                            });
                });
    }

    public Mono<LoungeDtos.LoungeState> end(AuthUser user, String loungeId) {
        return getOrLoadRoom(loungeId)
                .flatMap(room -> {
                    requireHost(room, user);
                    DjLounge lounge = room.lounge();
                    if (LoungeStatus.ENDED.equals(lounge.getStatus())) {
                        return Mono.just(room.snapshot(user));
                    }
                    lounge.setStatus(LoungeStatus.ENDED);
                    lounge.setEndedAt(System.currentTimeMillis());
                    int played = (int) Math.min(room.currentTrack() == null ? 0 : room.currentTrack().getDurationSeconds(),
                            room.currentTs(System.currentTimeMillis()));
                    return loungeRepository.save(lounge)
                            .flatMap(saved -> {
                                room.setLounge(saved);
                                room.bumpVersion();
                                LoungeDtos.LoungeState snapshot = room.snapshot(user);
                                room.broadcast("lounge.ended", Map.of(
                                        "loungeId", loungeId,
                                        "endedAt", saved.getEndedAt(),
                                        "reason", "host_ended"
                                ));
                                interactionService.recordForRoom(room, room.currentTrack(), played, true);
                                eventLogService.append(loungeId, user.id(), "lounge_ended", Map.of());
                                return queueSnapshotService.persistNow(room)
                                        .then(persistenceBuffer.flushNow())
                                        .thenReturn(snapshot)
                                        .doFinally(signal -> {
                                            room.clients().forEach(client -> client.close());
                                            roomRegistry.remove(loungeId);
                                        });
                            });
                });
    }

    public Mono<LoungeDtos.LoungeState> setLocked(AuthUser user, String loungeId, boolean locked) {
        return getOrLoadRoom(loungeId).flatMap(room -> {
            requireHost(room, user);
            DjLounge lounge = room.lounge();
            lounge.setLocked(locked);
            return loungeRepository.save(lounge).map(saved -> {
                room.setLounge(saved);
                room.bumpVersion();
                room.broadcast("lounge.settings.update", Map.of("locked", locked));
                eventLogService.append(loungeId, user.id(), "lounge_lock", Map.of("locked", locked));
                return room.snapshot(user);
            });
        });
    }

    public Mono<LoungeDtos.LoungeState> changeRole(AuthUser user, String loungeId, String targetUserId, String role) {
        if (!Roles.CO_DJ.equals(role) && !Roles.LISTENER.equals(role)) {
            return Mono.error(ApiException.badRequest("invalid_role", "Role must be CO_DJ or LISTENER"));
        }
        return getOrLoadRoom(loungeId).flatMap(room -> {
            requireHost(room, user);
            if (targetUserId.equals(room.lounge().getHostUserId())) {
                return Mono.error(ApiException.badRequest("cannot_change_host", "Transfer host ownership instead"));
            }
            return memberRepository.findByLoungeIdAndUserId(loungeId, targetUserId)
                    .switchIfEmpty(Mono.error(ApiException.notFound("member_not_found", "That user is not a member")))
                    .flatMap(member -> {
                        member.setRole(role);
                        return memberRepository.save(member).map(saved -> {
                            room.setMemberRole(targetUserId, role);
                            room.bumpVersion();
                            room.broadcast("lounge.roles.update", Map.of(
                                    "userId", targetUserId,
                                    "role", role
                            ));
                            eventLogService.append(loungeId, user.id(), "role_changed",
                                    Map.of("targetUserId", targetUserId, "role", role));
                            return room.snapshot(user);
                        });
                    });
        });
    }

    public Mono<LoungeDtos.LoungeState> transferHost(AuthUser user, String loungeId, String targetUserId) {
        return getOrLoadRoom(loungeId).flatMap(room -> {
            requireHost(room, user);
            return memberRepository.findByLoungeIdAndUserId(loungeId, targetUserId)
                    .switchIfEmpty(Mono.error(ApiException.notFound("member_not_found", "That user is not a member")))
                    .flatMap(target -> {
                        String oldHost = room.lounge().getHostUserId();
                        DjLounge lounge = room.lounge();
                        lounge.setHostUserId(targetUserId);
                        return loungeRepository.save(lounge)
                                .flatMap(saved -> {
                                    Mono<LoungeMember> oldHostUpdate = memberRepository
                                            .findByLoungeIdAndUserId(loungeId, oldHost)
                                            .flatMap(member -> {
                                                member.setRole(Roles.CO_DJ);
                                                return memberRepository.save(member);
                                            });
                                    target.setRole(Roles.HOST);
                                    return memberRepository.save(target)
                                            .then(oldHostUpdate)
                                            .then(userRepository.findById(targetUserId))
                                            .map(newHost -> {
                                                room.setLounge(saved);
                                                room.setHostDisplayName(newHost.getDisplayName());
                                                room.setMemberRole(targetUserId, Roles.HOST);
                                                room.setMemberRole(oldHost, Roles.CO_DJ);
                                                room.setHostDisconnected(false);
                                                room.bumpVersion();
                                                room.broadcast("lounge.host.transferred", Map.of(
                                                        "previousHostUserId", oldHost,
                                                        "newHostUserId", targetUserId,
                                                        "newHostDisplayName", newHost.getDisplayName(),
                                                        "reason", "manual_transfer"
                                                ));
                                                eventLogService.append(loungeId, user.id(), "host_transferred",
                                                        Map.of("previousHostUserId", oldHost, "newHostUserId", targetUserId));
                                                return room.snapshot(user);
                                            });
                                });
                    });
        });
    }

    public Mono<LoungeDtos.LoungeState> mute(AuthUser user, String loungeId, String targetUserId, boolean muted) {
        return getOrLoadRoom(loungeId).map(room -> {
            requireControl(room, user);
            room.setMuted(targetUserId, muted);
            room.bumpVersion();
            room.broadcast("lounge.moderation.update", Map.of(
                    "userId", targetUserId,
                    "muted", muted
            ));
            eventLogService.append(loungeId, user.id(), "moderation_mute",
                    Map.of("targetUserId", targetUserId, "muted", muted));
            return room.snapshot(user);
        });
    }

    public Mono<LoungeDtos.LoungeState> removeParticipant(AuthUser user, String loungeId, String targetUserId) {
        return getOrLoadRoom(loungeId).map(room -> {
            requireHost(room, user);
            room.removeUser(targetUserId);
            room.clients().stream()
                    .filter(client -> client.userId().equals(targetUserId))
                    .forEach(client -> client.close());
            room.bumpVersion();
            room.broadcast("lounge.moderation.update", Map.of(
                    "userId", targetUserId,
                    "removed", true
            ));
            eventLogService.append(loungeId, user.id(), "moderation_remove",
                    Map.of("targetUserId", targetUserId));
            return room.snapshot(user);
        });
    }

    public Mono<Void> ensureMembership(RoomState room, AuthUser user) {
        if (user.isAdmin() || room.isMember(user.id())) {
            return Mono.empty();
        }
        if (room.lounge().isLocked()) {
            return Mono.error(ApiException.forbidden("This lounge is locked"));
        }
        if (room.isRemoved(user.id())) {
            return Mono.error(ApiException.forbidden("You were removed from this lounge"));
        }
        long now = System.currentTimeMillis();
        return memberRepository.findByLoungeIdAndUserId(room.loungeId(), user.id())
                .flatMap(existing -> {
                    existing.setActive(true);
                    return memberRepository.save(existing);
                })
                .switchIfEmpty(Mono.defer(() -> memberRepository.save(LoungeMember.builder()
                        .id("lm_" + shortId())
                        .loungeId(room.loungeId())
                        .userId(user.id())
                        .role(Roles.LISTENER)
                        .active(true)
                        .joinedAt(now)
                        .build())))
                .doOnNext(member -> {
                    room.setMemberRole(user.id(), member.getRole());
                    room.setMemberJoinedAt(user.id(), member.getJoinedAt());
                })
                .then();
    }

    public Mono<RoomState> getOrLoadRoom(String loungeId) {
        Optional<RoomState> existing = roomRegistry.find(loungeId);
        if (existing.isPresent()) {
            return Mono.just(existing.get());
        }
        return loungeRepository.findById(loungeId)
                .switchIfEmpty(Mono.error(ApiException.notFound("lounge_not_found", "Lounge not found")))
                .flatMap(lounge -> {
                    if (LoungeStatus.ENDED.equals(lounge.getStatus())) {
                        return Mono.error(ApiException.conflict("lounge_ended", "This lounge has ended"));
                    }
                    return loadRoom(lounge);
                });
    }

    public Mono<RoomState> getOrLoadRoom(DjLounge lounge) {
        Optional<RoomState> existing = roomRegistry.find(lounge.getId());
        if (existing.isPresent()) {
            return Mono.just(existing.get());
        }
        return loadRoom(lounge);
    }

    private Mono<RoomState> loadRoom(DjLounge lounge) {
        Mono<Optional<Track>> currentTrack = lounge.getCurrentTrackId() == null
                ? Mono.just(Optional.empty())
                : trackRepository.findById(lounge.getCurrentTrackId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());

        Mono<List<RoomState.QueueItem>> queue = queueEntryRepository
                .findByLoungeIdOrderByQueuePositionAsc(lounge.getId())
                .collectList()
                .flatMap(entries -> {
                    if (entries.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    List<String> trackIds = entries.stream().map(QueueEntry::getTrackId).distinct().toList();
                    return trackRepository.findAllById(trackIds)
                            .collectMap(Track::getId)
                            .map(tracks -> entries.stream()
                                    .filter(entry -> tracks.containsKey(entry.getTrackId()))
                                    .map(entry -> new RoomState.QueueItem(
                                            entry.getId(), entry.getTrackId(), entry.getQueuePosition(),
                                            entry.getVoteCount(), entry.getAddedByUserId(), "Member",
                                            entry.getCreatedAt(), tracks.get(entry.getTrackId())))
                                    .toList());
                });

        Mono<List<LoungeMember>> members = memberRepository
                .findByLoungeIdAndActiveTrue(lounge.getId()).collectList();
        Mono<String> hostName = userRepository.findById(lounge.getHostUserId())
                .map(User::getDisplayName).defaultIfEmpty("Host");
        Mono<Optional<RoomState.ActiveBattle>> battle = battleRepository
                .findFirstByLoungeIdAndStatusOrderByOpenedAtDesc(lounge.getId(), "open")
                .flatMap(openBattle -> loadBattle(openBattle).map(Optional::of))
                .defaultIfEmpty(Optional.empty());

        return Mono.zip(currentTrack, queue, members, hostName, battle)
                .map(tuple -> {
                    Map<String, String> roles = new LinkedHashMap<>();
                    Map<String, Long> joined = new LinkedHashMap<>();
                    for (LoungeMember member : tuple.getT3()) {
                        roles.put(member.getUserId(), member.getRole());
                        joined.put(member.getUserId(), member.getJoinedAt());
                    }
                    roles.putIfAbsent(lounge.getHostUserId(), Roles.HOST);
                    RoomState room = new RoomState(lounge, tuple.getT1().orElse(null), tuple.getT2(),
                            roles, joined, tuple.getT4());
                    tuple.getT5().ifPresent(room::setActiveBattle);
                    room.setHostDisconnected(lounge.isHostDisconnected());
                    roomRegistry.put(room);
                    return room;
                });
    }

    private Mono<RoomState.ActiveBattle> loadBattle(SoundclashBattle battle) {
        return candidateRepository.findByBattleId(battle.getId())
                .collectList()
                .flatMap(candidates -> {
                    if (candidates.isEmpty()) {
                        return Mono.empty();
                    }
                    List<String> trackIds = candidates.stream().map(SoundclashCandidate::getTrackId).distinct().toList();
                    return trackRepository.findAllById(trackIds)
                            .collectMap(Track::getId)
                            .map(tracks -> {
                                List<RoomState.BattleCandidate> battleCandidates = candidates.stream()
                                        .filter(candidate -> tracks.containsKey(candidate.getTrackId()))
                                        .map(candidate -> new RoomState.BattleCandidate(
                                                candidate.getTrackId(), candidate.getSubmittedByUserId(),
                                                "Member", tracks.get(candidate.getTrackId())))
                                        .toList();
                                return new RoomState.ActiveBattle(battle.getId(), battle.getOpenedAt(),
                                        battle.getClosesAt(), battleCandidates);
                            });
                });
    }

    private Mono<List<RoomState.QueueItem>> initialQueue(DjLounge lounge, Track seed, AuthUser host, long now) {
        return trackRepository.findAllByOrderByCreatedAtAsc()
                .filter(track -> !track.getId().equals(seed.getId()))
                .collectList()
                .flatMap(catalog -> {
                    List<AcousticMatcher.ScoredCandidate> ranked = acousticMatcher.rank(
                            seed, catalog, 0.0, List.of(), lounge.getBpmTolerancePct());
                    List<RoomState.QueueItem> items = new ArrayList<>();
                    long position = 1000;
                    for (AcousticMatcher.ScoredCandidate candidate : ranked.stream().limit(3).toList()) {
                        items.add(new RoomState.QueueItem(
                                "qu_" + shortId(), candidate.track().getId(), position, 0,
                                host.id(), "Starter queue", now, candidate.track()));
                        position += 1000;
                    }
                    if (items.isEmpty()) {
                        return Mono.just(List.of());
                    }
                    List<QueueEntry> entries = items.stream()
                            .map(item -> QueueEntry.builder()
                                    .id(item.entryId())
                                    .loungeId(lounge.getId())
                                    .trackId(item.trackId())
                                    .queuePosition(item.position())
                                    .voteCount(0)
                                    .addedByUserId(item.addedByUserId())
                                    .createdAt(now)
                                    .build())
                            .toList();
                    return queueEntryRepository.saveAll(entries).then(Mono.just(items));
                });
    }

    private Mono<String> uniqueInviteCode() {
        String code = "SP-" + randomCode(4);
        return loungeRepository.findByInviteCode(code)
                .flatMap(existing -> uniqueInviteCode())
                .switchIfEmpty(Mono.just(code));
    }

    private static String randomCode(int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return builder.toString();
    }

    public static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private void requireHost(RoomState room, AuthUser user) {
        if (!user.isAdmin() && !user.id().equals(room.lounge().getHostUserId())) {
            throw ApiException.forbidden("Only the Host can perform this action");
        }
    }

    private void requireControl(RoomState room, AuthUser user) {
        if (!room.canControl(user)) {
            throw ApiException.forbidden("Only the Host or a Co-DJ can perform this action");
        }
    }
}
