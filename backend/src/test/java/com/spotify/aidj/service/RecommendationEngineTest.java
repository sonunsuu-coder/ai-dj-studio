package com.spotify.aidj.service;

import com.spotify.aidj.domain.Interaction;
import com.spotify.aidj.domain.Track;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Offline recommender evaluation. Precision@5 is measured on a synthetic but realistic
 * scenario: a listener who likes 124 BPM / 8A melodic house should receive unseen tracks
 * from that neighbourhood, not distant ambient tracks.
 */
class RecommendationEngineTest {

    private final RecommendationEngine engine = new RecommendationEngine();
    private final List<Track> tracks = new ArrayList<>();
    private final List<Interaction> interactions = new ArrayList<>();

    private static Track track(String id, double bpm, String key, double energy, double valence, String genre) {
        return Track.builder()
                .id(id)
                .title("Track " + id)
                .artist("Artist " + id)
                .durationSeconds(120)
                .bpm(bpm)
                .camelotKey(key)
                .energy(energy)
                .valence(valence)
                .genre(genre)
                .createdAt(0)
                .build();
    }

    private static Interaction interaction(String id, String userId, String trackId, boolean liked) {
        return Interaction.builder()
                .id(id)
                .userId(userId)
                .trackId(trackId)
                .loungeId("lg_test")
                .playedSeconds(110)
                .completed(true)
                .liked(liked)
                .createdAt(0)
                .build();
    }

    @BeforeEach
    void setUp() {
        tracks.add(track("t1", 124, "8A", 0.70, 0.60, "Melodic House"));
        tracks.add(track("t2", 124, "8A", 0.70, 0.60, "Melodic House"));
        tracks.add(track("t3", 124, "8A", 0.70, 0.60, "Melodic House"));
        tracks.add(track("r1", 126, "8A", 0.70, 0.60, "Melodic House"));
        tracks.add(track("r2", 124, "8B", 0.68, 0.60, "Melodic House"));
        tracks.add(track("r3", 122, "9A", 0.72, 0.62, "Melodic House"));
        tracks.add(track("r4", 125, "7A", 0.70, 0.58, "Melodic House"));

        String[][] distant = {
                {"x1", "88", "2A", "0.15", "0.20"},
                {"x2", "90", "3A", "0.18", "0.22"},
                {"x3", "92", "4A", "0.20", "0.24"},
                {"x4", "94", "5A", "0.22", "0.26"},
                {"x5", "96", "6A", "0.24", "0.28"},
                {"x6", "100", "7B", "0.26", "0.30"},
                {"x7", "102", "10B", "0.28", "0.32"},
                {"x8", "104", "11B", "0.30", "0.34"}
        };
        for (String[] row : distant) {
            tracks.add(track(row[0], Double.parseDouble(row[1]), row[2],
                    Double.parseDouble(row[3]), Double.parseDouble(row[4]), "Ambient"));
        }

        interactions.add(interaction("i1", "u1", "t1", true));
        interactions.add(interaction("i2", "u1", "t2", true));
        interactions.add(interaction("i3", "u1", "t3", true));
        interactions.add(interaction("i4", "u2", "t1", true));
        interactions.add(interaction("i5", "u2", "r1", true));
        interactions.add(interaction("i6", "u2", "r2", true));
        interactions.add(interaction("i7", "u3", "t2", true));
        interactions.add(interaction("i8", "u3", "r3", true));
        interactions.add(interaction("i9", "u4", "t3", true));
        interactions.add(interaction("i10", "u4", "r4", true));
        interactions.add(interaction("i11", "u5", "t1", true));
        interactions.add(interaction("i12", "u5", "r1", true));
    }

    @Test
    @DisplayName("Precision@5 on the labeled scenario is at least 0.6")
    void precisionAt5() {
        Set<String> relevant = Set.of("r1", "r2", "r3", "r4");
        double precision = engine.precisionAt5("u1", tracks, interactions, relevant);
        System.out.printf("Recommendation Precision@5: %.2f%n", precision);

        assertThat(precision)
                .withFailMessage("Precision@5 was %.2f, below the 0.6 target", precision)
                .isGreaterThanOrEqualTo(0.6);
    }

    @Test
    @DisplayName("unseen harmonic neighbours outrank distant genres and already-seen tracks")
    void rankingMakesSense() {
        List<RecommendationEngine.ScoredRecommendation> recommendations =
                engine.recommend("u1", tracks, interactions, 5);

        assertThat(recommendations).hasSize(5);
        assertThat(recommendations.get(0).track().getId()).isEqualTo("r1");
        assertThat(recommendations).extracting(r -> r.track().getId())
                .contains("r1", "r2", "r3", "r4");
        assertThat(recommendations).noneMatch(r -> r.track().getId().startsWith("x"));

        RecommendationEngine.ScoredRecommendation seen = recommendations.stream()
                .filter(r -> r.track().getId().equals("t1"))
                .findFirst()
                .orElse(null);
        // Seen tracks are penalised, so they normally fall out of the top five entirely.
        if (seen != null) {
            assertThat(seen.score()).isLessThan(recommendations.get(0).score());
        }
    }

    @Test
    @DisplayName("taste profile reflects the listener's weighted history")
    void tasteProfile() {
        RecommendationEngine.Taste taste = engine.taste("u1", tracks, interactions);

        assertThat(taste.tracksPlayed()).isEqualTo(3);
        assertThat(taste.averageBpm()).isEqualTo(124.0);
        assertThat(taste.preferredKeys()).contains("8A");
        assertThat(taste.topGenres()).contains("Melodic House");
        assertThat(taste.averageEnergy()).isEqualTo(0.7);
    }

    @Test
    @DisplayName("a cold-start listener still gets deterministic recommendations")
    void coldStart() {
        List<RecommendationEngine.ScoredRecommendation> recommendations =
                engine.recommend("new-user", tracks, interactions, 5);

        assertThat(recommendations).hasSize(5);
        assertThat(recommendations).allSatisfy(r -> assertThat(r.score()).isBetween(0.0, 1.0));
    }
}
