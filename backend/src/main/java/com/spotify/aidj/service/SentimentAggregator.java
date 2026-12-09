package com.spotify.aidj.service;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Rolling-window sentiment aggregator for a single room. Thread-safe; every chat message
 * contributes one sample and the window is pruned lazily on read/write.
 */
public class SentimentAggregator {

    private final int windowSeconds;
    private final Deque<Sample> samples = new ArrayDeque<>();

    public SentimentAggregator(int windowSeconds) {
        this.windowSeconds = Math.max(5, windowSeconds);
    }

    public synchronized void add(double score, long timestampMillis) {
        samples.addLast(new Sample(timestampMillis, clamp(score)));
        prune(timestampMillis);
    }

    public synchronized Snapshot snapshot(long nowMillis) {
        prune(nowMillis);
        if (samples.isEmpty()) {
            return new Snapshot(0.0, "neutral", 0, windowSeconds, 0.0, 0.0);
        }
        double sum = 0.0;
        int positive = 0;
        int negative = 0;
        for (Sample sample : samples) {
            sum += sample.score;
            if (sample.score > SentimentService.POSITIVE_THRESHOLD) {
                positive++;
            } else if (sample.score < SentimentService.NEGATIVE_THRESHOLD) {
                negative++;
            }
        }
        double average = sum / samples.size();
        double rounded = Math.round(average * 10_000.0) / 10_000.0;
        return new Snapshot(
                rounded,
                SentimentService.bucket(rounded),
                samples.size(),
                windowSeconds,
                round((double) positive / samples.size()),
                round((double) negative / samples.size())
        );
    }

    public int windowSeconds() {
        return windowSeconds;
    }

    private void prune(long nowMillis) {
        long cutoff = nowMillis - (windowSeconds * 1000L);
        while (!samples.isEmpty() && samples.peekFirst().timestamp < cutoff) {
            samples.removeFirst();
        }
    }

    private static double clamp(double score) {
        return Math.max(-1.0, Math.min(1.0, score));
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    private record Sample(long timestamp, double score) {
    }

    public record Snapshot(double score, String bucket, int sampleSize, int windowSeconds,
                           double positiveShare, double negativeShare) {
    }
}
