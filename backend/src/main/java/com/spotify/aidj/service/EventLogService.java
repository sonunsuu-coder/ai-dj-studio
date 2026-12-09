package com.spotify.aidj.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spotify.aidj.domain.QueueEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventLogService {

    private final PersistenceBuffer persistenceBuffer;
    private final ObjectMapper objectMapper;

    public void append(String loungeId, String userId, String type, Object payload) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException ex) {
            log.warn("Could not serialize event payload for {}", type, ex);
            json = "{}";
        }
        persistenceBuffer.enqueueEvent(QueueEvent.builder()
                .id("qe_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                .loungeId(loungeId)
                .userId(userId)
                .eventType(type)
                .payloadJson(json)
                .createdAt(System.currentTimeMillis())
                .build());
    }
}
