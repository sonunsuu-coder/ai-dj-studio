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

@Table("refresh_tokens")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefreshToken {
    @Id
    private String id;
    @Column("user_id")
    private String userId;
    @Column("token_hash")
    private String tokenHash;
    @Column("expires_at")
    private long expiresAt;
    private boolean revoked;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
