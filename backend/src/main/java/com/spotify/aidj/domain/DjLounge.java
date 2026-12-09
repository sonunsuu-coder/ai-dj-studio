package com.spotify.aidj.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

@Table("dj_lounges")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DjLounge {
    @Id
    private String id;
    @Column("host_user_id")
    private String hostUserId;
    @Column("invite_code")
    private String inviteCode;
    @Column("vibe_profile")
    private String vibeProfile;
    @Column("current_track_id")
    private String currentTrackId;
    @Column("current_track_started_at")
    private long currentTrackStartedAt;
    private String status;
    @Column("bpm_tolerance_pct")
    private double bpmTolerancePct;
    @Column("soundclash_enabled")
    private boolean soundclashEnabled;
    @Column("ai_verbosity")
    private String aiVerbosity;
    @Column("max_participants")
    private int maxParticipants;
    @Column("peak_participants")
    private int peakParticipants;
    private boolean locked;
    @Column("auto_dj")
    private boolean autoDj;
    @Column("host_disconnected")
    private boolean hostDisconnected;
    @Column("created_at")
    private long createdAt;
    @Column("ended_at")
    private Long endedAt;

    @Version
    private Long version;
}
