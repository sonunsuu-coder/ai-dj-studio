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

@Table("queue_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QueueEvent {
    @Id
    private String id;
    @Column("lounge_id")
    private String loungeId;
    @Column("user_id")
    private String userId;
    @Column("event_type")
    private String eventType;
    @Column("payload_json")
    private String payloadJson;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
