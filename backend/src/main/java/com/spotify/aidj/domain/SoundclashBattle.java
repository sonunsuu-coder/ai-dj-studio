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

@Table("soundclash_battles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SoundclashBattle {
    @Id
    private String id;
    @Column("lounge_id")
    private String loungeId;
    @Column("opened_at")
    private long openedAt;
    @Column("closes_at")
    private long closesAt;
    private String status;
    @Column("winning_track_id")
    private String winningTrackId;
    @Column("opened_by_user_id")
    private String openedByUserId;
    @Column("resolved_at")
    private Long resolvedAt;

    @Version
    private Long version;
}
