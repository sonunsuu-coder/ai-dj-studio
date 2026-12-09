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

@Table("chat_messages")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatMessage {
    @Id
    private String id;
    @Column("lounge_id")
    private String loungeId;
    @Column("user_id")
    private String userId;
    @Column("msg_type")
    private String msgType;
    private String body;
    @Column("sentiment_score")
    private double sentimentScore;
    @Column("sentiment_bucket")
    private String sentimentBucket;
    @Column("ts_seconds")
    private double tsSeconds;
    @Column("created_at")
    private long createdAt;

    @Version
    private Long version;
}
