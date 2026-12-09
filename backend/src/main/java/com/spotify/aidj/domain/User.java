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

@Table("users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {
    @Id
    private String id;
    private String email;
    @Column("display_name")
    private String displayName;
    @Column("password_hash")
    private String passwordHash;
    private String role;
    @Column("preferences_json")
    private String preferencesJson;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
