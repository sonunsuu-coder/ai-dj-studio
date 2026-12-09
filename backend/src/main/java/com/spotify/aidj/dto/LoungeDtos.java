package com.spotify.aidj.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class LoungeDtos {

    private LoungeDtos() {
    }

    public record CreateLoungeRequest(
            @NotBlank String seedTrackId,
            @NotBlank @Size(max = 80) String vibeProfile,
            @Min(2) @Max(200) Integer maxParticipants,
            @DecimalMin("0.0") @DecimalMax("25.0") Double bpmTolerancePct,
            Boolean soundclashEnabled,
            @Pattern(regexp = "quiet|normal|chatty", message = "aiVerbosity must be quiet, normal, or chatty") String aiVerbosity
    ) {
    }

    public record CreateLoungeResponse(
            String loungeId,
            String inviteCode,
            String status,
            String hostUserId,
            long createdAt
    ) {
    }

    public record JoinLoungeRequest(@NotBlank @Size(max = 16) String inviteCode) {
    }

    public record LoungeSummary(
            String id,
            String hostUserId,
            String hostDisplayName,
            String inviteCode,
            String vibeProfile,
            String status,
            String currentTrackId,
            String currentTrackTitle,
            int maxParticipants,
            int participantCount,
            long createdAt,
            Long endedAt,
            boolean soundclashEnabled,
            double bpmTolerancePct,
            String aiVerbosity,
            boolean locked,
            boolean autoDj,
            boolean hostDisconnected
    ) {
    }

    public record ParticipantView(
            String userId,
            String displayName,
            String role,
            boolean connected,
            boolean muted,
            long latencyMs
    ) {
    }

    public record QueueItemView(
            String trackId,
            String title,
            String artist,
            double bpm,
            String camelotKey,
            double energy,
            long position,
            int voteCount,
            String addedByUserId,
            String addedByName
    ) {
    }

    public record NowPlayingView(
            String trackId,
            String title,
            String artist,
            String audioAssetUrl,
            double bpm,
            String camelotKey,
            double energy,
            double valence,
            int durationSeconds,
            long startedAt,
            double currentTs,
            double progressPct
    ) {
    }

    public record SoundclashCandidateView(
            String trackId,
            String title,
            String artist,
            double bpm,
            String camelotKey,
            double energy,
            int voteCount,
            String submittedByUserId,
            String submittedByName
    ) {
    }

    public record SoundclashView(
            String battleId,
            String status,
            long openedAt,
            long closesAt,
            String winningTrackId,
            List<SoundclashCandidateView> candidates,
            int totalVotes
    ) {
    }

    public record SentimentView(
            double score,
            String bucket,
            int sampleSize,
            int windowSeconds,
            double positiveShare,
            double negativeShare
    ) {
    }

    public record ReactionView(String emoji, int count) {
    }

    public record ChatMessageView(
            String id,
            String userId,
            String displayName,
            String msgType,
            String body,
            double sentimentScore,
            String sentimentBucket,
            double tsSeconds,
            long createdAt,
            java.util.List<ReactionView> reactions
    ) {
    }

    public record LoungeState(
            LoungeSummary lounge,
            NowPlayingView nowPlaying,
            List<QueueItemView> queue,
            SoundclashView soundclash,
            List<SoundclashCandidateView> pendingCandidates,
            List<ParticipantView> participants,
            SentimentView sentiment,
            long version,
            long serverTime,
            boolean canControl
    ) {
    }

    public record AddTrackRequest(@NotBlank String trackId) {
    }

    public record SeekRequest(@DecimalMin("0.0") double currentTs) {
    }

    public record RoleChangeRequest(
            @NotBlank String userId,
            @NotBlank @Pattern(regexp = "CO_DJ|LISTENER", message = "role must be CO_DJ or LISTENER") String role
    ) {
    }

    public record TransferHostRequest(@NotBlank String userId) {
    }

    public record MuteRequest(@NotBlank String userId, boolean muted) {
    }

    public record RemoveParticipantRequest(@NotBlank String userId) {
    }

    public record LockRequest(boolean locked) {
    }

    public record ChatSendRequest(
            @NotBlank @Size(max = 500) String body
    ) {
    }

    public record ChatReactionRequest(
            @NotBlank String messageId,
            @NotBlank @Size(max = 16) String emoji
    ) {
    }
}
