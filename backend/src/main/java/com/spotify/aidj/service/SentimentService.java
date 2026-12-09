package com.spotify.aidj.service;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lexicon + negation aware sentiment scorer. Returns a score in [-1, 1] and a bucket.
 * This is intentionally explainable: every score comes from matched terms, not an opaque model.
 */
@Service
public class SentimentService {

    public static final double POSITIVE_THRESHOLD = 0.15;
    public static final double NEGATIVE_THRESHOLD = -0.15;

    private static final Pattern WORD = Pattern.compile("[a-z']+");

    private static final Set<String> NEGATORS = Set.of(
            "not", "no", "never", "dont", "don't", "isnt", "isn't", "wasnt", "wasn't",
            "cant", "can't", "wont", "won't", "aint", "ain't", "without", "neither", "nor"
    );

    private static final Map<String, Double> INTENSIFIERS = Map.ofEntries(
            Map.entry("very", 1.5), Map.entry("really", 1.5), Map.entry("super", 1.5),
            Map.entry("so", 1.3), Map.entry("extremely", 1.7), Map.entry("absolutely", 1.7),
            Map.entry("totally", 1.5), Map.entry("incredibly", 1.6), Map.entry("damn", 1.4),
            Map.entry("slightly", 0.6), Map.entry("kinda", 0.6), Map.entry("somewhat", 0.6),
            Map.entry("little", 0.6)
    );

    private static final Map<String, Double> POSITIVE = new HashMap<>();
    private static final Map<String, Double> NEGATIVE = new HashMap<>();
    private static final Map<String, Double> EMOJI = new HashMap<>();

    static {
        for (String word : List.of("love", "loved", "loving", "lovely", "amazing", "awesome",
                "great", "good", "nice", "fire", "banger", "vibing", "vibe", "vibes", "happy",
                "excited", "best", "perfect", "brilliant", "sick", "dope", "lit", "yes", "yay",
                "wow", "enjoy", "enjoying", "fantastic", "incredible", "beautiful", "smooth",
                "chill", "energetic", "fun", "party", "dance", "groovy", "solid", "fresh",
                "clean", "wicked", "legendary", "goat", "slaps", "bop", "anthem", "masterpiece",
                "goosebumps", "uplifting", "flawless", "unreal", "insane", "blessed", "win")) {
            POSITIVE.put(word, 1.0);
        }
        for (String word : List.of("hate", "hated", "hating", "terrible", "awful", "bad", "worst",
                "boring", "trash", "garbage", "sucks", "sucked", "annoying", "tired", "sleepy",
                "quiet", "disappointing", "disappointed", "lame", "cringe", "noise", "headache",
                "sad", "angry", "mid", "overrated", "repetitive", "messy", "chaotic", "unbearable",
                "painful", "dull", "dead", "empty", "awkward", "weird", "wrong", "broken", "skip",
                "stop", "enough", "yawn", "nope", "ugh")) {
            NEGATIVE.put(word, 1.0);
        }
        POSITIVE.put("masterpiece", 1.6);
        POSITIVE.put("legendary", 1.5);
        POSITIVE.put("goosebumps", 1.5);
        POSITIVE.put("flawless", 1.5);
        POSITIVE.put("unreal", 1.4);
        POSITIVE.put("insane", 1.4);
        POSITIVE.put("banger", 1.4);
        POSITIVE.put("anthem", 1.4);
        NEGATIVE.put("worst", 1.6);
        NEGATIVE.put("terrible", 1.5);
        NEGATIVE.put("unbearable", 1.5);
        NEGATIVE.put("garbage", 1.5);
        NEGATIVE.put("hate", 1.5);
        NEGATIVE.put("headache", 1.3);

        EMOJI.put("🔥", 1.5);
        EMOJI.put("❤️", 1.4);
        EMOJI.put("❤", 1.4);
        EMOJI.put("😍", 1.5);
        EMOJI.put("🎉", 1.3);
        EMOJI.put("😄", 1.1);
        EMOJI.put("😊", 1.0);
        EMOJI.put("👍", 1.1);
        EMOJI.put("💃", 1.2);
        EMOJI.put("🕺", 1.2);
        EMOJI.put("✨", 1.0);
        EMOJI.put("🙌", 1.2);
        EMOJI.put("🥳", 1.3);
        EMOJI.put("💯", 1.2);
        EMOJI.put("😴", -1.4);
        EMOJI.put("💤", -1.3);
        EMOJI.put("😞", -1.2);
        EMOJI.put("😠", -1.4);
        EMOJI.put("😡", -1.5);
        EMOJI.put("👎", -1.2);
        EMOJI.put("🙄", -1.1);
        EMOJI.put("😒", -1.1);
        EMOJI.put("🤢", -1.4);
        EMOJI.put("😢", -1.1);
    }

    public SentimentResult score(String text) {
        if (text == null || text.isBlank()) {
            return new SentimentResult(0.0, "neutral", 0, 0);
        }
        String lower = text.toLowerCase();
        Matcher matcher = WORD.matcher(lower);
        List<String> tokens = matcher.results().map(r -> r.group()).toList();

        double sum = 0.0;
        int positiveHits = 0;
        int negativeHits = 0;

        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            Double positive = POSITIVE.get(token);
            Double negative = NEGATIVE.get(token);
            if (positive == null && negative == null) {
                continue;
            }
            double weight = positive != null ? positive : -negative;
            double multiplier = 1.0;
            if (i > 0) {
                Double intensifier = INTENSIFIERS.get(tokens.get(i - 1));
                if (intensifier != null) {
                    multiplier = intensifier;
                }
            }
            boolean negated = false;
            for (int back = Math.max(0, i - 3); back < i; back++) {
                if (NEGATORS.contains(tokens.get(back))) {
                    negated = true;
                    break;
                }
            }
            if (negated) {
                weight = -weight;
            }
            weight *= multiplier;
            sum += weight;
            if (weight > 0) {
                positiveHits++;
            } else if (weight < 0) {
                negativeHits++;
            }
        }

        for (Map.Entry<String, Double> entry : EMOJI.entrySet()) {
            int count = countOccurrences(lower, entry.getKey());
            if (count > 0) {
                sum += entry.getValue() * count;
                if (entry.getValue() > 0) {
                    positiveHits += count;
                } else {
                    negativeHits += count;
                }
            }
        }

        double score = Math.tanh(sum / 2.5);
        score = Math.round(score * 10_000.0) / 10_000.0;
        return new SentimentResult(score, bucket(score), positiveHits, negativeHits);
    }

    public static String bucket(double score) {
        if (score > POSITIVE_THRESHOLD) {
            return "positive";
        }
        if (score < NEGATIVE_THRESHOLD) {
            return "negative";
        }
        return "neutral";
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = 0;
        while ((index = haystack.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    public record SentimentResult(double score, String bucket, int positiveHits, int negativeHits) {
    }
}
