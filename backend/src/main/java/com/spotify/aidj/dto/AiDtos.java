package com.spotify.aidj.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AiDtos {

    private AiDtos() {
    }

    public record SegueRequest(
            @NotBlank String currentTrackId,
            @DecimalMin("0.0") double currentTs,
            List<String> candidateTrackIds,
            @DecimalMin("-1.0") @DecimalMax("1.0") Double currentSentimentScore
    ) {
    }

    public record MatchReason(
            double bpmDeltaPct,
            String camelotRelation,
            String tempoRelation,
            double energyFit,
            double harmonicScore,
            double recencyScore,
            double totalScore,
            double targetEnergy
    ) {
    }

    public record SegueResponse(
            String selectedTrackId,
            MatchReason matchReason,
            String transitionScript,
            List<String> sourceEvents,
            String generatedAt
    ) {
    }

    public record AskRequest(
            @NotBlank @Size(max = 500) String question,
            String trackId
    ) {
    }

    public record Citation(
            String id,
            int ts,
            String type,
            String text,
            String sourceRef
    ) {
    }

    public record AskResponse(
            String answer,
            boolean grounded,
            List<Citation> citations,
            String trackId,
            String generatedAt
    ) {
    }

    public record SoundclashOpenRequest(
            @DecimalMin("5.0") @DecimalMax("600.0") Double durationSeconds,
            List<String> candidateTrackIds
    ) {
    }

    public record SoundclashVoteRequest(@NotBlank String candidateTrackId) {
    }

    public record SoundclashResolveRequest(String winningTrackId) {
    }
}
