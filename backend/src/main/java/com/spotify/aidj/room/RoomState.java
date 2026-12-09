package com.spotify.aidj.room;

import com.spotify.aidj.domain.DjLounge;
import com.spotify.aidj.domain.Track;
import com.spotify.aidj.dto.LoungeDtos;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.service.SentimentAggregator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Authoritative, in-memory state for one lounge. All queue/battle mutations are serialized by
 * {@link #lock}; snapshots are built under the same lock so clients can never observe a
 * partially applied reorder. Persistence is handled asynchronously by the services.
 */
public class RoomState {

    public static final int RECENT_TRACK_LIMIT = 20;

    private final String loungeId;
    private final ReentrantLock lock = new ReentrantLock();
    private final SentimentAggregator sentiment = new SentimentAggregator(60);
    private final Map<String, RoomClient> clients = new ConcurrentHashMap<>();
    private final Map<String, PresenceEntry> presence = new ConcurrentHashMap<>();
    private final Map<String, String> memberRoles = new ConcurrentHashMap<>();
    private final Map<String, Long> memberJoinedAt = new ConcurrentHashMap<>();
    private final Set<String> mutedUserIds = ConcurrentHashMap.newKeySet();
    private final Set<String> removedUserIds = ConcurrentHashMap.newKeySet();
    private final Map<String, Set<String>> votes = new ConcurrentHashMap<>();
    private final List<QueueItem> queue = new ArrayList<>();
    private final List<PendingCandidate> pendingCandidates = new ArrayList<>();
    private final Deque<String> recentTrackIds = new ArrayDeque<>();
    private final AtomicLong version = new AtomicLong(0);
    private final AtomicBoolean queueDirty = new AtomicBoolean(false);

    private volatile DjLounge lounge;
    private volatile Track currentTrack;
    private volatile long currentTrackStartedAt;
    private volatile ActiveBattle activeBattle;
    private volatile String hostDisplayName;
    private volatile boolean hostDisconnected;
    private volatile boolean transitionInProgress;
    private volatile long autoAdvanceHoldUntil;
    private volatile long lastActivityAt;

    public RoomState(DjLounge lounge, Track currentTrack, List<QueueItem> queue,
                     Map<String, String> memberRoles, Map<String, Long> memberJoinedAt,
                     String hostDisplayName) {
        this.lounge = lounge;
        this.loungeId = lounge.getId();
        this.currentTrack = currentTrack;
        this.currentTrackStartedAt = lounge.getCurrentTrackStartedAt();
        this.hostDisplayName = hostDisplayName;
        this.hostDisconnected = lounge.isHostDisconnected();
        this.lastActivityAt = System.currentTimeMillis();
        if (queue != null) {
            this.queue.addAll(queue);
            this.queue.sort(Comparator.comparingLong(QueueItem::position));
            for (QueueItem item : queue) {
                votes.put(item.trackId(), ConcurrentHashMap.newKeySet());
                if (item.voteCount() > 0) {
                    // Persisted counts survive a restart; individual voter identities do not.
                    votes.get(item.trackId()).add("persisted:" + item.trackId());
                }
            }
        }
        if (memberRoles != null) {
            this.memberRoles.putAll(memberRoles);
        }
        if (memberJoinedAt != null) {
            this.memberJoinedAt.putAll(memberJoinedAt);
        }
    }

    public String loungeId() { return loungeId; }
    public DjLounge lounge() { return lounge; }
    public void setLounge(DjLounge lounge) { this.lounge = lounge; }
    public Track currentTrack() { return currentTrack; }
    public long currentTrackStartedAt() { return currentTrackStartedAt; }
    public ActiveBattle activeBattle() { return activeBattle; }
    public String hostDisplayName() { return hostDisplayName; }
    public void setHostDisplayName(String hostDisplayName) { this.hostDisplayName = hostDisplayName; }
    public boolean hostDisconnected() { return hostDisconnected; }
    public void setHostDisconnected(boolean hostDisconnected) { this.hostDisconnected = hostDisconnected; }
    public boolean transitionInProgress() { return transitionInProgress; }
    public void setTransitionInProgress(boolean transitionInProgress) { this.transitionInProgress = transitionInProgress; }
    public boolean autoAdvanceHeld(long now) { return autoAdvanceHoldUntil > now; }
    public void holdAutoAdvance(long until) { this.autoAdvanceHoldUntil = until; }
    public void clearAutoAdvanceHold() { this.autoAdvanceHoldUntil = 0; }
    public SentimentAggregator sentiment() { return sentiment; }
    public long version() { return version.get(); }
    public long bumpVersion() { return version.incrementAndGet(); }
    public long lastActivityAt() { return lastActivityAt; }
    public void touch() { this.lastActivityAt = System.currentTimeMillis(); }
    public boolean queueDirty() { return queueDirty.get(); }
    public void markQueueDirty() { queueDirty.set(true); }
    public void clearQueueDirty() { queueDirty.set(false); }
    public ReentrantLock lock() { return lock; }

    public List<QueueItem> queue() {
        lock.lock();
        try {
            return List.copyOf(queue);
        } finally {
            lock.unlock();
        }
    }

    public List<QueueItem> queueUnsafe() {
        return queue;
    }

    public void replaceQueue(List<QueueItem> items) {
        queue.clear();
        queue.addAll(items);
        queue.sort(Comparator.comparingLong(QueueItem::position));
    }

    public void setCurrentTrack(Track track, long startedAt) {
        this.currentTrack = track;
        this.currentTrackStartedAt = startedAt;
    }

    public double currentTs(long now) {
        Track track = currentTrack;
        if (track == null || currentTrackStartedAt <= 0) {
            return 0;
        }
        double elapsed = Math.max(0, (now - currentTrackStartedAt) / 1000.0);
        return Math.min(track.getDurationSeconds(), elapsed);
    }

    public void addRecentTrack(String trackId) {
        recentTrackIds.remove(trackId);
        recentTrackIds.addFirst(trackId);
        while (recentTrackIds.size() > RECENT_TRACK_LIMIT) {
            recentTrackIds.removeLast();
        }
    }

    public List<String> recentTrackIds() {
        lock.lock();
        try {
            return List.copyOf(recentTrackIds);
        } finally {
            lock.unlock();
        }
    }

    public Set<String> votesFor(String trackId) {
        return votes.computeIfAbsent(trackId, key -> ConcurrentHashMap.newKeySet());
    }

    public void clearVotes(String trackId) {
        votes.remove(trackId);
    }

    public void setActiveBattle(ActiveBattle battle) {
        this.activeBattle = battle;
    }

    public void clearActiveBattle() {
        this.activeBattle = null;
    }

    public List<PendingCandidate> pendingCandidates() {
        lock.lock();
        try {
            return List.copyOf(pendingCandidates);
        } finally {
            lock.unlock();
        }
    }

    public void addPendingCandidate(PendingCandidate candidate) {
        pendingCandidates.removeIf(existing -> existing.trackId().equals(candidate.trackId()));
        pendingCandidates.add(candidate);
    }

    public void removePendingCandidates(List<String> trackIds) {
        pendingCandidates.removeIf(candidate -> trackIds.contains(candidate.trackId()));
    }

    public boolean isMember(String userId) {
        return userId != null && (userId.equals(lounge.getHostUserId()) || memberRoles.containsKey(userId));
    }

    public String memberRole(String userId) {
        return memberRoles.get(userId);
    }

    public void setMemberRole(String userId, String role) {
        memberRoles.put(userId, role);
    }

    public void removeMemberRole(String userId) {
        memberRoles.remove(userId);
    }

    public Map<String, String> memberRoles() {
        return Map.copyOf(memberRoles);
    }

    public long memberJoinedAt(String userId) {
        return memberJoinedAt.getOrDefault(userId, 0L);
    }

    public void setMemberJoinedAt(String userId, long joinedAt) {
        memberJoinedAt.put(userId, joinedAt);
    }

    public boolean isMuted(String userId) {
        return mutedUserIds.contains(userId);
    }

    public void setMuted(String userId, boolean muted) {
        if (muted) {
            mutedUserIds.add(userId);
        } else {
            mutedUserIds.remove(userId);
        }
        PresenceEntry entry = presence.get(userId);
        if (entry != null) {
            entry.muted = muted;
        }
    }

    public boolean isRemoved(String userId) {
        return removedUserIds.contains(userId);
    }

    public void removeUser(String userId) {
        removedUserIds.add(userId);
    }

    public void allowUser(String userId) {
        removedUserIds.remove(userId);
    }

    public boolean canControl(AuthUser viewer) {
        if (viewer == null) {
            return false;
        }
        if (viewer.isAdmin()) {
            return true;
        }
        if (viewer.id().equals(lounge.getHostUserId())) {
            return true;
        }
        return "CO_DJ".equals(memberRoles.get(viewer.id()));
    }

    public PresenceChange addClient(RoomClient client) {
        clients.put(client.connectionId(), client);
        synchronized (presence) {
            PresenceEntry entry = presence.get(client.userId());
            boolean joined = entry == null;
            if (entry == null) {
                entry = new PresenceEntry(client.userId(), client.displayName(),
                        memberRoles.getOrDefault(client.userId(), client.role()),
                        System.currentTimeMillis());
                presence.put(client.userId(), entry);
            }
            entry.connections++;
            entry.displayName = client.displayName();
            entry.role = memberRoles.getOrDefault(client.userId(), client.role());
            entry.lastSeen = System.currentTimeMillis();
            entry.latencyMs = client.latencyMs();
            touch();
            return new PresenceChange(joined, entry.view(), presence.size());
        }
    }

    public Optional<PresenceChange> removeClient(String connectionId) {
        RoomClient client = clients.remove(connectionId);
        if (client == null) {
            return Optional.empty();
        }
        synchronized (presence) {
            PresenceEntry entry = presence.get(client.userId());
            if (entry == null) {
                return Optional.empty();
            }
            entry.connections--;
            if (entry.connections > 0) {
                return Optional.empty();
            }
            presence.remove(client.userId());
            touch();
            return Optional.of(new PresenceChange(false, entry.view(), presence.size()));
        }
    }

    public void updateLatency(String userId, long latencyMs) {
        PresenceEntry entry = presence.get(userId);
        if (entry != null) {
            entry.latencyMs = Math.max(0, latencyMs);
        }
    }

    public int participantCount() {
        return presence.size();
    }

    public Set<String> presentUserIds() {
        return Set.copyOf(presence.keySet());
    }

    public List<RoomClient> clients() {
        return List.copyOf(clients.values());
    }

    public void broadcast(String event, Object payload) {
        for (RoomClient client : clients.values()) {
            if (client.isOpen()) {
                client.send(event, payload);
            }
        }
    }

    public void sendToUser(String userId, String event, Object payload) {
        for (RoomClient client : clients.values()) {
            if (client.userId().equals(userId) && client.isOpen()) {
                client.send(event, payload);
            }
        }
    }

    public LoungeDtos.LoungeState snapshot(AuthUser viewer) {
        lock.lock();
        try {
            long now = System.currentTimeMillis();
            List<LoungeDtos.QueueItemView> queueView = queue.stream()
                    .sorted(Comparator.comparingLong(QueueItem::position))
                    .map(item -> new LoungeDtos.QueueItemView(
                            item.trackId(),
                            item.track().getTitle(),
                            item.track().getArtist(),
                            item.track().getBpm(),
                            item.track().getCamelotKey(),
                            item.track().getEnergy(),
                            item.position(),
                            item.voteCount(),
                            item.addedByUserId(),
                            item.addedByName()))
                    .toList();

            LoungeDtos.NowPlayingView nowPlaying = null;
            Track track = currentTrack;
            if (track != null) {
                double ts = currentTs(now);
                double progress = track.getDurationSeconds() <= 0 ? 0
                        : Math.min(100.0, (ts / track.getDurationSeconds()) * 100.0);
                nowPlaying = new LoungeDtos.NowPlayingView(
                        track.getId(), track.getTitle(), track.getArtist(), track.getAudioAssetUrl(),
                        track.getBpm(), track.getCamelotKey(), track.getEnergy(), track.getValence(),
                        track.getDurationSeconds(), currentTrackStartedAt, round(ts), round(progress));
            }

            LoungeDtos.SoundclashView soundclashView = null;
            ActiveBattle battle = activeBattle;
            if (battle != null) {
                List<LoungeDtos.SoundclashCandidateView> candidates = battle.candidates().stream()
                        .map(candidate -> new LoungeDtos.SoundclashCandidateView(
                                candidate.track().getId(),
                                candidate.track().getTitle(),
                                candidate.track().getArtist(),
                                candidate.track().getBpm(),
                                candidate.track().getCamelotKey(),
                                candidate.track().getEnergy(),
                                battle.voteCount(candidate.track().getId()),
                                candidate.submittedByUserId(),
                                candidate.submittedByName()))
                        .toList();
                soundclashView = new LoungeDtos.SoundclashView(
                        battle.battleId(), battle.status(), battle.openedAt(), battle.closesAt(),
                        battle.winningTrackId(), candidates, battle.totalVotes());
            }

            List<LoungeDtos.SoundclashCandidateView> pendingView = pendingCandidates.stream()
                    .map(candidate -> new LoungeDtos.SoundclashCandidateView(
                            candidate.track().getId(),
                            candidate.track().getTitle(),
                            candidate.track().getArtist(),
                            candidate.track().getBpm(),
                            candidate.track().getCamelotKey(),
                            candidate.track().getEnergy(),
                            0,
                            candidate.submittedByUserId(),
                            candidate.submittedByName()))
                    .toList();

            List<LoungeDtos.ParticipantView> participants = presence.values().stream()
                    .map(PresenceEntry::view)
                    .sorted(Comparator.comparing(LoungeDtos.ParticipantView::displayName))
                    .toList();

            SentimentAggregator.Snapshot sentimentSnapshot = sentiment.snapshot(now);
            LoungeDtos.SentimentView sentimentView = new LoungeDtos.SentimentView(
                    sentimentSnapshot.score(), sentimentSnapshot.bucket(), sentimentSnapshot.sampleSize(),
                    sentimentSnapshot.windowSeconds(), sentimentSnapshot.positiveShare(),
                    sentimentSnapshot.negativeShare());

            LoungeDtos.LoungeSummary summary = summary(now);
            return new LoungeDtos.LoungeState(
                    summary,
                    nowPlaying,
                    queueView,
                    soundclashView,
                    pendingView,
                    participants,
                    sentimentView,
                    version.get(),
                    now,
                    canControl(viewer)
            );
        } finally {
            lock.unlock();
        }
    }

    public LoungeDtos.LoungeSummary summary(long now) {
        Track track = currentTrack;
        return new LoungeDtos.LoungeSummary(
                lounge.getId(),
                lounge.getHostUserId(),
                hostDisplayName,
                lounge.getInviteCode(),
                lounge.getVibeProfile(),
                lounge.getStatus(),
                lounge.getCurrentTrackId(),
                track == null ? null : track.getTitle(),
                lounge.getMaxParticipants(),
                presence.size(),
                lounge.getCreatedAt(),
                lounge.getEndedAt(),
                lounge.isSoundclashEnabled(),
                lounge.getBpmTolerancePct(),
                lounge.getAiVerbosity(),
                lounge.isLocked(),
                lounge.isAutoDj(),
                hostDisconnected
        );
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public record QueueItem(String entryId, String trackId, long position, int voteCount,
                            String addedByUserId, String addedByName, long addedAt, Track track) {
        public QueueItem withVotes(int votes) {
            return new QueueItem(entryId, trackId, position, votes, addedByUserId, addedByName, addedAt, track);
        }

        public QueueItem withPosition(long newPosition) {
            return new QueueItem(entryId, trackId, newPosition, voteCount, addedByUserId, addedByName, addedAt, track);
        }
    }

    public record PendingCandidate(String trackId, String submittedByUserId, String submittedByName,
                                   long addedAt, Track track) {
    }

    public record BattleCandidate(String trackId, String submittedByUserId, String submittedByName, Track track) {
    }

    public record PresenceChange(boolean joined, LoungeDtos.ParticipantView participant, int participantCount) {
    }

    public static class PresenceEntry {
        private final String userId;
        private final long connectedAt;
        private String displayName;
        private String role;
        private int connections;
        private boolean muted;
        private long latencyMs;
        private long lastSeen;

        public PresenceEntry(String userId, String displayName, String role, long connectedAt) {
            this.userId = userId;
            this.displayName = displayName;
            this.role = role;
            this.connectedAt = connectedAt;
        }

        public LoungeDtos.ParticipantView view() {
            return new LoungeDtos.ParticipantView(userId, displayName, role, true, muted, latencyMs);
        }
    }

    public static class ActiveBattle {
        private final String battleId;
        private final long openedAt;
        private final long closesAt;
        private final List<BattleCandidate> candidates;
        private final Map<String, String> votesByUser = new LinkedHashMap<>();
        private String status = "open";
        private String winningTrackId;

        public ActiveBattle(String battleId, long openedAt, long closesAt, List<BattleCandidate> candidates) {
            this.battleId = battleId;
            this.openedAt = openedAt;
            this.closesAt = closesAt;
            this.candidates = List.copyOf(candidates);
        }

        public String battleId() { return battleId; }
        public long openedAt() { return openedAt; }
        public long closesAt() { return closesAt; }
        public List<BattleCandidate> candidates() { return candidates; }
        public String status() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String winningTrackId() { return winningTrackId; }
        public void setWinningTrackId(String winningTrackId) { this.winningTrackId = winningTrackId; }

        public synchronized void vote(String userId, String trackId) {
            votesByUser.put(userId, trackId);
        }

        public synchronized int voteCount(String trackId) {
            return (int) votesByUser.values().stream().filter(trackId::equals).count();
        }

        public synchronized int totalVotes() {
            return votesByUser.size();
        }

        public synchronized Map<String, Integer> tally() {
            Map<String, Integer> tally = new LinkedHashMap<>();
            for (BattleCandidate candidate : candidates) {
                tally.put(candidate.trackId(), voteCount(candidate.trackId()));
            }
            return tally;
        }

        public synchronized Optional<String> winner() {
            String best = null;
            int bestVotes = -1;
            for (BattleCandidate candidate : candidates) {
                int count = voteCount(candidate.trackId());
                if (count > bestVotes) {
                    bestVotes = count;
                    best = candidate.trackId();
                }
            }
            return Optional.ofNullable(best);
        }

        public synchronized Map<String, String> votesByUser() {
            return Map.copyOf(votesByUser);
        }
    }
}
