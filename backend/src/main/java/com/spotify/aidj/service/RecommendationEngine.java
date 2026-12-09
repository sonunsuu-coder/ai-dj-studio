package com.spotify.aidj.service;

import com.spotify.aidj.domain.Interaction;
import com.spotify.aidj.domain.Track;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hybrid recommender: content-based acoustic similarity plus item-item collaborative
 * filtering derived from co-listening interactions. Pure and deterministic for offline eval.
 */
@Component
public class RecommendationEngine {

    public record ScoredRecommendation(Track track, double score, double contentScore,
                                       double collaborativeScore, String reason) {
    }

    public record Taste(double averageBpm, double minBpm, double maxBpm, List<String> preferredKeys,
                        double averageEnergy, double averageValence, List<String> topGenres,
                        long tracksPlayed) {
    }

    public List<ScoredRecommendation> recommend(String userId, List<Track> tracks,
                                                List<Interaction> interactions, int limit) {
        if (tracks == null || tracks.isEmpty()) {
            return List.of();
        }
        Map<String, Track> byId = indexTracks(tracks);
        List<Interaction> userInteractions = interactions == null ? List.of() : interactions.stream()
                .filter(i -> userId.equals(i.getUserId()))
                .filter(i -> byId.containsKey(i.getTrackId()))
                .toList();
        Taste taste = taste(userId, tracks, interactions);
        Map<String, Set<String>> trackUsers = trackUsers(interactions, byId.keySet());
        Set<String> seen = userInteractions.stream().map(Interaction::getTrackId).collect(HashSet::new, Set::add, Set::addAll);
        Map<String, Double> seenWeights = userWeights(userInteractions);

        List<ScoredRecommendation> scored = new ArrayList<>();
        for (Track track : tracks) {
            double content = contentScore(track, taste);
            double collaborative = collaborativeScore(track.getId(), trackUsers, seenWeights);
            double hybrid = (0.6 * content) + (0.4 * collaborative);
            boolean alreadySeen = seen.contains(track.getId());
            if (alreadySeen) {
                hybrid *= 0.35;
            }
            String reason = reason(track, taste, content, collaborative, alreadySeen);
            scored.add(new ScoredRecommendation(track, round(hybrid), round(content), round(collaborative), reason));
        }
        scored.sort(Comparator.comparingDouble(ScoredRecommendation::score).reversed()
                .thenComparing(r -> r.track().getId()));
        return scored.stream().limit(Math.max(1, limit)).toList();
    }

    public Taste taste(String userId, List<Track> tracks, List<Interaction> interactions) {
        Map<String, Track> byId = indexTracks(tracks);
        List<Interaction> userInteractions = interactions == null ? List.of() : interactions.stream()
                .filter(i -> userId.equals(i.getUserId()))
                .filter(i -> byId.containsKey(i.getTrackId()))
                .toList();
        if (userInteractions.isEmpty()) {
            double avgBpm = tracks.stream().mapToDouble(Track::getBpm).average().orElse(0);
            double avgEnergy = tracks.stream().mapToDouble(Track::getEnergy).average().orElse(0);
            double avgValence = tracks.stream().mapToDouble(Track::getValence).average().orElse(0);
            List<String> keys = tracks.stream().map(Track::getCamelotKey).distinct().limit(3).toList();
            List<String> genres = tracks.stream().map(Track::getGenre).filter(g -> g != null && !g.isBlank())
                    .distinct().limit(3).toList();
            return new Taste(round(avgBpm), round(avgBpm), round(avgBpm), keys,
                    round(avgEnergy), round(avgValence), genres, 0);
        }

        double weightSum = 0;
        double bpmSum = 0;
        double energySum = 0;
        double valenceSum = 0;
        double minBpm = Double.MAX_VALUE;
        double maxBpm = 0;
        Map<String, Double> keyWeights = new HashMap<>();
        Map<String, Double> genreWeights = new HashMap<>();

        for (Interaction interaction : userInteractions) {
            Track track = byId.get(interaction.getTrackId());
            double weight = interactionWeight(interaction);
            weightSum += weight;
            bpmSum += track.getBpm() * weight;
            energySum += track.getEnergy() * weight;
            valenceSum += track.getValence() * weight;
            minBpm = Math.min(minBpm, track.getBpm());
            maxBpm = Math.max(maxBpm, track.getBpm());
            keyWeights.merge(track.getCamelotKey(), weight, Double::sum);
            if (track.getGenre() != null && !track.getGenre().isBlank()) {
                genreWeights.merge(track.getGenre(), weight, Double::sum);
            }
        }
        if (weightSum <= 0) {
            weightSum = 1;
        }
        List<String> keys = keyWeights.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(3).map(Map.Entry::getKey).toList();
        List<String> genres = genreWeights.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(3).map(Map.Entry::getKey).toList();
        return new Taste(
                round(bpmSum / weightSum),
                round(minBpm == Double.MAX_VALUE ? 0 : minBpm),
                round(maxBpm),
                keys,
                round(energySum / weightSum),
                round(valenceSum / weightSum),
                genres,
                userInteractions.size()
        );
    }

    public double precisionAt5(String userId, List<Track> tracks, List<Interaction> trainInteractions,
                               Set<String> relevantTrackIds) {
        List<ScoredRecommendation> recommendations = recommend(userId, tracks, trainInteractions, 5);
        if (recommendations.isEmpty() || relevantTrackIds == null || relevantTrackIds.isEmpty()) {
            return 0.0;
        }
        int hits = 0;
        for (ScoredRecommendation recommendation : recommendations) {
            if (relevantTrackIds.contains(recommendation.track().getId())) {
                hits++;
            }
        }
        return (double) hits / 5.0;
    }

    private double contentScore(Track track, Taste taste) {
        double bpmSim;
        if (taste.averageBpm() <= 0) {
            bpmSim = 0.5;
        } else {
            double deltaPct = TempoUtils.effectiveDeltaPct(taste.averageBpm(), track.getBpm());
            bpmSim = clamp(1.0 - (deltaPct / 25.0), 0.0, 1.0);
        }
        double keySim = 0.5;
        if (!taste.preferredKeys().isEmpty()) {
            keySim = 0.2;
            CamelotKey candidate = CamelotKey.parse(track.getCamelotKey());
            for (String key : taste.preferredKeys()) {
                CamelotKey preferred = CamelotKey.parse(key);
                if (candidate.code().equals(preferred.code())) {
                    keySim = 1.0;
                    break;
                }
                if (candidate.isCompatibleWith(preferred)) {
                    keySim = Math.max(keySim, 0.8);
                }
            }
        }
        double energySim = clamp(1.0 - Math.abs(track.getEnergy() - taste.averageEnergy()), 0.0, 1.0);
        double valenceSim = clamp(1.0 - Math.abs(track.getValence() - taste.averageValence()), 0.0, 1.0);
        return clamp((0.35 * bpmSim) + (0.25 * keySim) + (0.25 * energySim) + (0.15 * valenceSim), 0.0, 1.0);
    }

    private double collaborativeScore(String candidateTrackId, Map<String, Set<String>> trackUsers,
                                      Map<String, Double> seenWeights) {
        if (seenWeights.isEmpty()) {
            return 0.0;
        }
        Set<String> candidateUsers = trackUsers.getOrDefault(candidateTrackId, Set.of());
        if (candidateUsers.isEmpty()) {
            return 0.0;
        }
        double weightedSum = 0;
        double weightSum = 0;
        for (Map.Entry<String, Double> entry : seenWeights.entrySet()) {
            if (entry.getKey().equals(candidateTrackId)) {
                continue;
            }
            Set<String> otherUsers = trackUsers.getOrDefault(entry.getKey(), Set.of());
            if (otherUsers.isEmpty()) {
                continue;
            }
            int intersection = 0;
            for (String user : candidateUsers) {
                if (otherUsers.contains(user)) {
                    intersection++;
                }
            }
            double cosine = intersection / Math.sqrt((double) candidateUsers.size() * otherUsers.size());
            weightedSum += cosine * entry.getValue();
            weightSum += entry.getValue();
        }
        return weightSum == 0 ? 0.0 : clamp(weightedSum / weightSum, 0.0, 1.0);
    }

    private Map<String, Set<String>> trackUsers(List<Interaction> interactions, Set<String> validTrackIds) {
        Map<String, Set<String>> result = new HashMap<>();
        if (interactions == null) {
            return result;
        }
        for (Interaction interaction : interactions) {
            if (!validTrackIds.contains(interaction.getTrackId())) {
                continue;
            }
            result.computeIfAbsent(interaction.getTrackId(), key -> new HashSet<>()).add(interaction.getUserId());
        }
        return result;
    }

    private Map<String, Double> userWeights(List<Interaction> interactions) {
        Map<String, Double> weights = new LinkedHashMap<>();
        for (Interaction interaction : interactions) {
            weights.merge(interaction.getTrackId(), interactionWeight(interaction), Double::sum);
        }
        return weights;
    }

    private double interactionWeight(Interaction interaction) {
        double weight = 1.0;
        if (interaction.isLiked()) {
            weight += 1.5;
        }
        if (interaction.isCompleted()) {
            weight += 0.5;
        }
        weight += Math.min(1.0, Math.max(0, interaction.getPlayedSeconds()) / 120.0);
        return weight;
    }

    private String reason(Track track, Taste taste, double content, double collaborative, boolean seen) {
        if (seen) {
            return "A track from your history that still fits your " + Math.round(taste.averageBpm()) + " BPM profile";
        }
        if (collaborative >= content && collaborative > 0.15) {
            return "Co-listeners with your taste played this alongside your favorites";
        }
        return "Matches your " + Math.round(taste.averageBpm()) + " BPM, "
                + (taste.preferredKeys().isEmpty() ? "open-key" : taste.preferredKeys().get(0))
                + " and energy " + String.format(java.util.Locale.ROOT, "%.2f", taste.averageEnergy()) + " taste";
    }

    private Map<String, Track> indexTracks(List<Track> tracks) {
        Map<String, Track> byId = new LinkedHashMap<>();
        for (Track track : tracks) {
            byId.put(track.getId(), track);
        }
        return byId;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
