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

@Table("lounge_members")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoungeMember {
    @Id
    private String id;
    @Column("lounge_id")
    private String loungeId;
    @Column("user_id")
    private String userId;
    private String role;
    private boolean active;
    @Column("joined_at")
    private long joinedAt;
    @Column("left_at")
    private Long leftAt;

    @Version
    private Long version;
}
