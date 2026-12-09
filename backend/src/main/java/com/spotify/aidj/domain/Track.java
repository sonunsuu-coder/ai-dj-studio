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

@Table("tracks")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Track {
    @Id
    private String id;
    private String title;
    private String artist;
    @Column("duration_seconds")
    private int durationSeconds;
    @Column("audio_asset_url")
    private String audioAssetUrl;
    private double bpm;
    @Column("camelot_key")
    private String camelotKey;
    private double energy;
    private double valence;
    private String genre;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
