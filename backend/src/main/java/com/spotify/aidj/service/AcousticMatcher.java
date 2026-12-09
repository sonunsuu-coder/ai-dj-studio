package com.spotify.aidj.service;

import com.spotify.aidj.domain.Track;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Deterministic acoustic segue matcher.
 *
 * Hard constraints:
 *  - BPM within +/- tolerance of the current track, or a clean half/double-time multiple.
 *  - Camelot key identical, relative (same number, opposite letter), or adjacent (same letter).
 *
 * Ranking: 50% harmonic closeness, 30% energy-curve fit vs sentiment, 20% recency.
 */
@Component
public class AcousticMatcher {

    public static final int RECENCY_WINDOW = 10;

    public record ScoredCandidate(
            Track track,
            double bpmDeltaPct,
            String tempoRelation,
            String camelotRelation,
            double harmonicScore,
            double energyFit,
            double recencyScore,
            double totalScore,
            double targetEnergy
    ) {
    }

    public boolean isValidSegue(Track current, Track candidate, double tolerancePct) {
        if (current == null || candidate == null) {
            return false;
        }
        if (!TempoUtils.isCompatible(current.getBpm(), candidate.getBpm(), tolerancePct)) {
            return false;
        }
        CamelotKey currentKey = CamelotKey.parse(current.getCamelotKey());
        CamelotKey candidateKey = CamelotKey.parse(candidate.getCamelotKey());
        return currentKey.isCompatibleWith(candidateKey);
    }

    public List<ScoredCandidate> rank(Track current,
                                      List<Track> candidates,
                                      double sentimentScore,
                                      List<String> recentTrackIds,
                                      double tolerancePct) {
        double clampedSentiment = Math.max(-1.0, Math.min(1.0, sentimentScore));
        double targetEnergy = clamp(current.getEnergy() + (0.25 * clampedSentiment), 0.05, 1.0);
        Set<String> recent = recentTrackIds == null ? Set.of() : Set.copyOf(recentTrackIds);
        List<String> recentOrder = recentTrackIds == null ? List.of() : recentTrackIds;
        CamelotKey currentKey = CamelotKey.parse(current.getCamelotKey());

        List<ScoredCandidate> scored = new ArrayList<>();
        for (Track candidate : candidates) {
            if (candidate == null || candidate.getId().equals(current.getId())) {
                continue;
            }
            if (!TempoUtils.isCompatible(current.getBpm(), candidate.getBpm(), tolerancePct)) {
                continue;
            }
            CamelotKey candidateKey;
            try {
                candidateKey = CamelotKey.parse(candidate.getCamelotKey());
            } catch (IllegalArgumentException ex) {
                continue;
            }
            String camelotRelation = currentKey.relationTo(candidateKey);
            if ("clash".equals(camelotRelation)) {
                continue;
            }
            double harmonic = switch (camelotRelation) {
                case "same" -> 1.0;
                case "relative" -> 0.9;
                case "adjacent" -> 0.8;
                default -> 0.0;
            };
            double energyFit = clamp(1.0 - Math.abs(candidate.getEnergy() - targetEnergy), 0.0, 1.0);
            double recency = recencyScore(candidate.getId(), recent, recentOrder);
            double total = (0.5 * harmonic) + (0.3 * energyFit) + (0.2 * recency);
            scored.add(new ScoredCandidate(
                    candidate,
                    round(TempoUtils.effectiveDeltaPct(current.getBpm(), candidate.getBpm())),
                    TempoUtils.relation(current.getBpm(), candidate.getBpm(), tolerancePct),
                    camelotRelation,
                    round(harmonic),
                    round(energyFit),
                    round(recency),
                    round(total),
                    round(targetEnergy)
            ));
        }
        scored.sort(Comparator.comparingDouble(ScoredCandidate::totalScore).reversed()
                .thenComparingDouble(ScoredCandidate::bpmDeltaPct)
                .thenComparing(sc -> sc.track().getId()));
        return scored;
    }

    private double recencyScore(String trackId, Set<String> recent, List<String> recentOrder) {
        if (!recent.contains(trackId)) {
            return 1.0;
        }
        int index = recentOrder.indexOf(trackId);
        if (index < 0 || index >= RECENCY_WINDOW) {
            return 1.0;
        }
        return clamp(1.0 - ((index + 1.0) / RECENCY_WINDOW), 0.0, 1.0);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
