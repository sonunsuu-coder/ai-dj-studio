package com.spotify.aidj.service;

/**
 * Tempo compatibility helpers shared by the segue matcher and the recommender.
 * A candidate is compatible when it is within the tolerance of the current BPM
 * directly, or when it is a clean half-time / double-time multiple.
 */
public final class TempoUtils {

    private TempoUtils() {
    }

    public static double effectiveDeltaPct(double currentBpm, double candidateBpm) {
        if (currentBpm <= 0 || candidateBpm <= 0) {
            return 100.0;
        }
        double direct = Math.abs(candidateBpm - currentBpm) / currentBpm;
        double doubleTime = Math.abs(candidateBpm - (currentBpm * 2.0)) / (currentBpm * 2.0);
        double halfTime = Math.abs(candidateBpm - (currentBpm / 2.0)) / (currentBpm / 2.0);
        return Math.min(direct, Math.min(doubleTime, halfTime)) * 100.0;
    }

    public static String relation(double currentBpm, double candidateBpm, double tolerancePct) {
        if (currentBpm <= 0 || candidateBpm <= 0) {
            return "none";
        }
        double tolerance = (Math.max(0, tolerancePct) / 100.0) + 1e-9;
        if (Math.abs(candidateBpm - currentBpm) / currentBpm <= tolerance) {
            return "direct";
        }
        if (Math.abs(candidateBpm - (currentBpm * 2.0)) / (currentBpm * 2.0) <= tolerance) {
            return "double_time";
        }
        if (Math.abs(candidateBpm - (currentBpm / 2.0)) / (currentBpm / 2.0) <= tolerance) {
            return "half_time";
        }
        return "incompatible";
    }

    public static boolean isCompatible(double currentBpm, double candidateBpm, double tolerancePct) {
        return !"incompatible".equals(relation(currentBpm, candidateBpm, tolerancePct));
    }
}
