package com.spotify.aidj.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class TrackDtos {

    public static final String CAMELOT_PATTERN = "^(1[0-2]|[1-9])[AB]$";

    private TrackDtos() {
    }

    public record AcousticProfile(
            double bpm,
            String camelotKey,
            double energy,
            double valence
    ) {
    }

    public record TimelineEventView(
            String id,
            int ts,
            String type,
            String text,
            String sourceRef
    ) {
    }

    public record TrackSummary(
            String id,
            String title,
            String artist,
            int durationSeconds,
            String audioAssetUrl,
            String genre,
            AcousticProfile acoustic
    ) {
    }

    public record TrackDetail(
            String id,
            String title,
            String artist,
            int durationSeconds,
            String audioAssetUrl,
            String genre,
            AcousticProfile acoustic,
            List<TimelineEventView> timeline,
            long createdAt
    ) {
    }

    public record AcousticProfileResponse(
            String trackId,
            String title,
            String artist,
            AcousticProfile acoustic,
            List<TimelineEventView> timeline
    ) {
    }

    public record TimelineInput(
            @Min(0) @Max(36000) int ts,
            @NotBlank @Pattern(regexp = "sample_credit|trivia|glossary|artist_bio", message = "type must be sample_credit, trivia, glossary, or artist_bio") String type,
            @NotBlank @Size(max = 1000) String text,
            @Size(max = 120) String sourceRef
    ) {
    }

    public record TrackCreateRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 200) String artist,
            @Min(1) @Max(3600) int durationSeconds,
            @Size(max = 500) String audioAssetUrl,
            @NotNull @DecimalMin("20.0") @DecimalMax("300.0") Double bpm,
            @NotBlank @Pattern(regexp = CAMELOT_PATTERN, message = "Camelot key must be 1A-12A or 1B-12B") String camelotKey,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double energy,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double valence,
            @Size(max = 80) String genre,
            @Valid List<TimelineInput> timeline
    ) {
    }

    public record TrackUpdateRequest(
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 200) String artist,
            @Min(1) @Max(3600) int durationSeconds,
            @Size(max = 500) String audioAssetUrl,
            @NotNull @DecimalMin("20.0") @DecimalMax("300.0") Double bpm,
            @NotBlank @Pattern(regexp = CAMELOT_PATTERN, message = "Camelot key must be 1A-12A or 1B-12B") String camelotKey,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double energy,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double valence,
            @Size(max = 80) String genre,
            @Valid List<TimelineInput> timeline
    ) {
    }
}
