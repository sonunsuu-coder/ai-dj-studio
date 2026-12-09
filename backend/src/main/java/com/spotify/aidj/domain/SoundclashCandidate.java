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

@Table("soundclash_candidates")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SoundclashCandidate {
    @Id
    private String id;
    @Column("battle_id")
    private String battleId;
    @Column("track_id")
    private String trackId;
    @Column("submitted_by_user_id")
    private String submittedByUserId;
    @Column("vote_count")
    private int voteCount;

    @Version
    private Long version;
}
