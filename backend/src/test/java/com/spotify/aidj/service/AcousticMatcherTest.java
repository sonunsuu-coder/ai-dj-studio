package com.spotify.aidj.service;

import com.spotify.aidj.domain.Track;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Section 6.2 hard segue rules. These tests pin the behaviour that must never regress:
 * BPM +/-8% or a clean half/double-time multiple, and Camelot same/relative/adjacent only.
 */
class AcousticMatcherTest {

    private final AcousticMatcher matcher = new AcousticMatcher();

    private static Track track(String id, double bpm, String key, double energy) {
        return Track.builder()
                .id(id)
                .title("Track " + id)
                .artist("Test Artist")
                .durationSeconds(120)
                .bpm(bpm)
                .camelotKey(key)
                .energy(energy)
                .valence(0.5)
                .genre("Test")
                .createdAt(0)
                .build();
    }

    @Test
    @DisplayName("same key inside the BPM window is a valid segue")
    void sameKeyWithinTolerance() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 128, "8A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 115, "8A", 0.6), 8)).isTrue();
    }

    @Test
    @DisplayName("relative key (same number, opposite letter) is allowed")
    void relativeKeyIsAllowed() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 122, "8B", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "8B", 0.6), track("b", 126, "8A", 0.6), 8)).isTrue();
    }

    @Test
    @DisplayName("adjacent keys on the same letter are allowed, including the 12 -> 1 wrap")
    void adjacentKeysAreAllowed() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 124, "9A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 124, "7A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "1A", 0.6), track("b", 124, "12A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "12A", 0.6), track("b", 124, "1A", 0.6), 8)).isTrue();
    }

    @Test
    @DisplayName("Camelot clashes are rejected even when the tempo matches")
    void camelotClashIsRejected() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 124, "10A", 0.6), 8)).isFalse();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 124, "9B", 0.6), 8)).isFalse();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 124, "8B", 0.6), 8)).isTrue();
    }

    @Test
    @DisplayName("BPM outside +/-8% is rejected")
    void tempoOutsideToleranceIsRejected() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 140, "8A", 0.6), 8)).isFalse();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 105, "8A", 0.6), 8)).isFalse();
    }

    @Test
    @DisplayName("the tolerance boundary is inclusive at exactly 8%")
    void toleranceBoundaryIsInclusive() {
        double upper = 124 * 1.08;
        double justOutside = upper + 0.05;
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", upper, "8A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", justOutside, "8A", 0.6), 8)).isFalse();
    }

    @Test
    @DisplayName("half-time and double-time multiples are treated as clean segues")
    void halfAndDoubleTimeAreAllowed() {
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 62, "8A", 0.4), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 62, "8A", 0.4), track("b", 124, "8A", 0.6), 8)).isTrue();
        assertThat(matcher.isValidSegue(track("a", 128, "8B", 0.8), track("b", 64, "8B", 0.4), 8)).isTrue();
        // A 1.5x move is not a clean half/double relationship.
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.6), track("b", 186, "8A", 0.6), 8)).isFalse();
    }

    @Test
    @DisplayName("ranking excludes clashes and incompatible tempo, and prefers the best harmonic + energy fit")
    void rankingAppliesHardFiltersAndScores() {
        Track current = track("current", 124, "8A", 0.5);
        Track same = track("same", 126, "8A", 0.5);
        Track relative = track("relative", 124, "8B", 0.5);
        Track adjacent = track("adjacent", 124, "9A", 0.5);
        Track clash = track("clash", 124, "10A", 0.5);
        Track tempo = track("tempo", 140, "8A", 0.5);

        List<AcousticMatcher.ScoredCandidate> ranked = matcher.rank(
                current, List.of(clash, tempo, adjacent, relative, same), 0.0, List.of(), 8);

        assertThat(ranked).extracting(sc -> sc.track().getId())
                .containsExactly("same", "relative", "adjacent");
        assertThat(ranked.get(0).camelotRelation()).isEqualTo("same");
        assertThat(ranked.get(0).totalScore()).isGreaterThan(ranked.get(1).totalScore());
    }

    @Test
    @DisplayName("recently played tracks lose the recency component")
    void recencyPenaltyIsApplied() {
        Track current = track("current", 124, "8A", 0.5);
        Track fresh = track("fresh", 125, "8A", 0.5);
        Track recent = track("recent", 125, "8A", 0.5);

        List<AcousticMatcher.ScoredCandidate> ranked = matcher.rank(
                current, List.of(recent, fresh), 0.0, List.of("recent"), 8);

        assertThat(ranked).extracting(sc -> sc.track().getId()).containsExactly("fresh", "recent");
        assertThat(ranked.get(0).recencyScore()).isEqualTo(1.0);
        assertThat(ranked.get(1).recencyScore()).isLessThan(1.0);
    }

    @Test
    @DisplayName("positive room sentiment raises the target energy")
    void sentimentRaisesTargetEnergy() {
        Track current = track("current", 124, "8A", 0.5);
        Track energetic = track("energetic", 124, "8A", 0.75);
        Track mellow = track("mellow", 124, "8A", 0.45);

        List<AcousticMatcher.ScoredCandidate> ranked = matcher.rank(
                current, List.of(mellow, energetic), 1.0, List.of(), 8);

        assertThat(ranked.get(0).track().getId()).isEqualTo("energetic");
        assertThat(ranked.get(0).targetEnergy()).isGreaterThan(current.getEnergy());
    }

    @Test
    @DisplayName("null inputs are never a valid segue")
    void nullSafety() {
        assertThat(matcher.isValidSegue(null, track("b", 124, "8A", 0.5), 8)).isFalse();
        assertThat(matcher.isValidSegue(track("a", 124, "8A", 0.5), null, 8)).isFalse();
    }
}
