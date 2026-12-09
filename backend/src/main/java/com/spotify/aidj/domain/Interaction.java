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

@Table("interactions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Interaction {
    @Id
    private String id;
    @Column("user_id")
    private String userId;
    @Column("track_id")
    private String trackId;
    @Column("lounge_id")
    private String loungeId;
    @Column("played_seconds")
    private int playedSeconds;
    private boolean completed;
    private boolean liked;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
