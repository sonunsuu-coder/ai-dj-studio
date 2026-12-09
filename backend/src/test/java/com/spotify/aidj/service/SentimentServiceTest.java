package com.spotify.aidj.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sentiment acceptance test. The PRD requires >=85% accuracy on our own labeled set.
 * The set below is deliberately balanced across positive, negative, and neutral chat,
 * and includes negation, intensifiers, slang, and emoji.
 */
class SentimentServiceTest {

    private final SentimentService sentiment = new SentimentService();

    private record Example(String text, String expected) {
    }

    private static final List<Example> LABELED = List.of(
            // positive
            new Example("This track is absolutely amazing", "positive"),
            new Example("Love this set so much", "positive"),
            new Example("The bassline is unreal", "positive"),
            new Example("What a banger", "positive"),
            new Example("This drop is fire", "positive"),
            new Example("Best night ever", "positive"),
            new Example("The vibes are immaculate", "positive"),
            new Example("Such a smooth transition", "positive"),
            new Example("I'm loving this groove", "positive"),
            new Example("Absolutely brilliant mixing", "positive"),
            new Example("This is my favorite anthem", "positive"),
            new Example("The crowd is going insane", "positive"),
            new Example("Beautiful chords, great energy", "positive"),
            new Example("This set is legendary", "positive"),
            new Example("I have goosebumps", "positive"),
            new Example("Perfect blend of house and disco", "positive"),
            new Example("So happy right now", "positive"),
            new Example("This track slaps", "positive"),
            new Example("The room is vibing", "positive"),
            new Example("🔥🔥🔥", "positive"),
            new Example("This is sick", "positive"),
            new Example("Groovy and fresh", "positive"),
            new Example("Such a clean mix", "positive"),
            new Example("Incredible energy tonight", "positive"),
            new Example("I love this community", "positive"),
            new Example("Amazing set, thank you", "positive"),
            new Example("The DJ is legendary", "positive"),
            new Example("This melody is beautiful", "positive"),
            new Example("What a masterpiece", "positive"),
            new Example("The drop is unreal", "positive"),
            // negative
            new Example("This track is terrible", "negative"),
            new Example("I hate this transition", "negative"),
            new Example("So boring", "negative"),
            new Example("The mix is awful", "negative"),
            new Example("Worst set ever", "negative"),
            new Example("This is trash", "negative"),
            new Example("The queue is messy", "negative"),
            new Example("This song sucks", "negative"),
            new Example("Really annoying", "negative"),
            new Example("I'm disappointed", "negative"),
            new Example("The set is repetitive and dull", "negative"),
            new Example("This is painful", "negative"),
            new Example("The room is dead", "negative"),
            new Example("What a headache", "negative"),
            new Example("Ugh, not this again", "negative"),
            new Example("This is garbage", "negative"),
            new Example("The vocals are cringe", "negative"),
            new Example("Nothing but noise", "negative"),
            new Example("I can't enjoy this", "negative"),
            new Example("The energy is dead", "negative"),
            new Example("This transition is wrong", "negative"),
            new Example("Skip this one", "negative"),
            new Example("Overrated and repetitive", "negative"),
            new Example("The mix is messy", "negative"),
            new Example("I'm tired of this loop", "negative"),
            new Example("This is unbearable", "negative"),
            new Example("Not good at all", "negative"),
            new Example("I don't love it", "negative"),
            new Example("👎", "negative"),
            new Example("😴😴", "negative"),
            // neutral
            new Example("The track is 128 BPM in 8A", "neutral"),
            new Example("Camelot 8A to 8B is a relative move", "neutral"),
            new Example("Can you play something else?", "neutral"),
            new Example("What time does the set start?", "neutral"),
            new Example("The next track is by Aurora Circuit", "neutral"),
            new Example("I'm standing near the bar", "neutral"),
            new Example("The lounge has fifty listeners", "neutral"),
            new Example("This is a demo room", "neutral"),
            new Example("Okay", "neutral"),
            new Example("The queue has four tracks", "neutral"),
            new Example("Half-time means 62 BPM against 124 BPM", "neutral"),
            new Example("I use an AI DJ for transitions", "neutral"),
            new Example("The audio is generated", "neutral"),
            new Example("Soundclash opens in ninety seconds", "neutral"),
            new Example("The host is DJ Vega", "neutral")
    );

    @Test
    @DisplayName("accuracy on the labeled chat set is at least 85%")
    void labeledSetAccuracy() {
        int correct = 0;
        StringBuilder misses = new StringBuilder();
        for (Example example : LABELED) {
            String actual = sentiment.score(example.text()).bucket();
            if (actual.equals(example.expected())) {
                correct++;
            } else {
                misses.append("\n  \"").append(example.text()).append("\" expected ")
                        .append(example.expected()).append(" but was ").append(actual)
                        .append(" (").append(sentiment.score(example.text()).score()).append(')');
            }
        }
        double accuracy = (double) correct / LABELED.size();
        System.out.printf("Sentiment accuracy: %.4f (%d/%d)%n", accuracy, correct, LABELED.size());
        assertThat(accuracy)
                .withFailMessage("Sentiment accuracy %.3f (%d/%d) is below 0.85. Misses:%s",
                        accuracy, correct, LABELED.size(), misses)
                .isGreaterThanOrEqualTo(0.85);
    }

    @Test
    @DisplayName("negation flips polarity")
    void negationFlipsPolarity() {
        assertThat(sentiment.score("I love this").bucket()).isEqualTo("positive");
        assertThat(sentiment.score("I don't love this").bucket()).isEqualTo("negative");
        assertThat(sentiment.score("This is good").bucket()).isEqualTo("positive");
        assertThat(sentiment.score("This is not good").bucket()).isEqualTo("negative");
    }

    @Test
    @DisplayName("intensifiers increase the magnitude")
    void intensifiersIncreaseMagnitude() {
        double plain = sentiment.score("amazing").score();
        double intensified = sentiment.score("absolutely amazing").score();
        assertThat(intensified).isGreaterThan(plain);
    }

    @Test
    @DisplayName("emoji contribute to the score")
    void emojiContribute() {
        assertThat(sentiment.score("🔥🔥").bucket()).isEqualTo("positive");
        assertThat(sentiment.score("😴").bucket()).isEqualTo("negative");
        assertThat(sentiment.score("🔥😴").score()).isBetween(-0.2, 0.2);
    }

    @Test
    @DisplayName("empty and blank input is neutral")
    void blankIsNeutral() {
        assertThat(sentiment.score(null).bucket()).isEqualTo("neutral");
        assertThat(sentiment.score("   ").bucket()).isEqualTo("neutral");
    }
}
