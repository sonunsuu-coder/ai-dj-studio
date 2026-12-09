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

@Table("queue_entries")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QueueEntry {
    @Id
    private String id;
    @Column("lounge_id")
    private String loungeId;
    @Column("track_id")
    private String trackId;
    @Column("queue_position")
    private long queuePosition;
    @Column("vote_count")
    private int voteCount;
    @Column("added_by_user_id")
    private String addedByUserId;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
