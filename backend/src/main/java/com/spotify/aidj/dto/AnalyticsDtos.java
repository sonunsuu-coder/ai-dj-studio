package com.spotify.aidj.dto;

import java.util.List;

public final class AnalyticsDtos {

    private AnalyticsDtos() {
    }

    public record SentimentPoint(long timestamp, double score, int sampleSize) {
    }

    public record SessionAnalytics(
            String loungeId,
            String vibeProfile,
            String status,
            long startedAt,
            Long endedAt,
            long durationSeconds,
            int peakParticipants,
            long battlesCount,
            long aiQuestionsAsked,
            long chatMessages,
            long votes,
            long segues,
            long queueAdds,
            double averageSentiment,
            List<SentimentPoint> sentimentTimeline
    ) {
    }

    public record TasteProfile(
            double averageBpm,
            double minBpm,
            double maxBpm,
            List<String> preferredKeys,
            double averageEnergy,
            double averageValence,
            List<String> topGenres,
            long tracksPlayed
    ) {
    }

    public record RecommendationView(
            TrackDtos.TrackSummary track,
            double score,
            double contentScore,
            double collaborativeScore,
            String reason
    ) {
    }

    public record HistoryItem(
            String loungeId,
            String vibeProfile,
            String role,
            String status,
            long joinedAt,
            Long endedAt
    ) {
    }

    public record DashboardResponse(
            AuthDtos.UserView user,
            List<LoungeDtos.LoungeSummary> activeLounges,
            List<LoungeDtos.LoungeSummary> hostedLounges,
            List<HistoryItem> history,
            TasteProfile tasteProfile,
            List<RecommendationView> recommendations
    ) {
    }
}
