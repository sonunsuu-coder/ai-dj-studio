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

@Table("track_timeline_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TrackTimelineEvent {
    @Id
    private String id;
    @Column("track_id")
    private String trackId;
    @Column("ts_seconds")
    private int tsSeconds;
    @Column("event_type")
    private String eventType;
    @Column("text_content")
    private String textContent;
    @Column("source_ref")
    private String sourceRef;

    @Version
    private Long version;
}
