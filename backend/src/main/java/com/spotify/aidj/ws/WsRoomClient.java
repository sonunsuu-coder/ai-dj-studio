package com.spotify.aidj.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spotify.aidj.room.RoomClient;
import com.spotify.aidj.security.AuthUser;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * WebSocket-backed {@link RoomClient}. All outbound frames go through a single unicast sink so
 * concurrent broadcasts cannot interleave or corrupt a frame; the handler subscribes once.
 */
public class WsRoomClient implements RoomClient {

    private final String connectionId;
    private final AuthUser user;
    private final WebSocketSession session;
    private final ObjectMapper objectMapper;
    private final Sinks.Many<String> outbound = Sinks.many().unicast().onBackpressureBuffer();
    private final Sinks.Empty<Void> closed = Sinks.empty();
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicLong latencyMs = new AtomicLong(0);

    public WsRoomClient(String connectionId, AuthUser user, WebSocketSession session, ObjectMapper objectMapper) {
        this.connectionId = connectionId;
        this.user = user;
        this.session = session;
        this.objectMapper = objectMapper;
    }

    public Flux<String> outbound() {
        return outbound.asFlux();
    }

    public Mono<Void> closed() {
        return closed.asMono();
    }

    public void setLatency(long latency) {
        latencyMs.set(Math.max(0, latency));
    }

    public String pingFrame() {
        return frame("ping", Map.of("serverTime", System.currentTimeMillis()));
    }

    @Override
    public String connectionId() {
        return connectionId;
    }

    @Override
    public String userId() {
        return user.id();
    }

    @Override
    public String displayName() {
        return user.displayName();
    }

    @Override
    public String role() {
        return user.role();
    }

    @Override
    public long latencyMs() {
        return latencyMs.get();
    }

    @Override
    public boolean isOpen() {
        return open.get();
    }

    @Override
    public synchronized void send(String event, Object payload) {
        if (!open.get()) {
            return;
        }
        outbound.tryEmitNext(frame(event, payload));
    }

    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            outbound.tryEmitComplete();
            closed.tryEmitEmpty();
            session.close().subscribe();
        }
    }

    private String frame(String event, Object payload) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put("event", event);
        frame.put("data", payload);
        frame.put("serverTime", System.currentTimeMillis());
        try {
            return objectMapper.writeValueAsString(frame);
        } catch (JsonProcessingException ex) {
            return "{\"event\":\"error\",\"data\":{\"code\":\"serialization_error\"}}";
        }
    }
}
