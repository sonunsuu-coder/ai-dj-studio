package com.spotify.aidj.service;

import com.spotify.aidj.security.Roles;

import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Deterministic host failover policy: promote the earliest-joined connected Co-DJ, otherwise
 * freeze host-only mutations until the Host reconnects. Extracted as a pure function so the
 * behavior can be tested without sockets or a database.
 */
public final class HostFailoverPolicy {

    private HostFailoverPolicy() {
    }

    public record Decision(String newHostUserId, boolean freezeQueueMutations) {
    }

    public static Decision decide(String disconnectedHostId,
                                  Map<String, String> memberRoles,
                                  Map<String, Long> joinedAt,
                                  Set<String> presentUserIds) {
        Optional<String> candidate = memberRoles.entrySet().stream()
                .filter(entry -> Roles.CO_DJ.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .filter(userId -> !userId.equals(disconnectedHostId))
                .filter(presentUserIds::contains)
                .min(Comparator.comparingLong(userId -> joinedAt.getOrDefault(userId, Long.MAX_VALUE)));
        return candidate
                .map(userId -> new Decision(userId, false))
                .orElseGet(() -> new Decision(null, true));
    }
}
