package com.spotify.aidj.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spotify.aidj.dto.AiDtos;
import com.spotify.aidj.exception.ApiException;
import com.spotify.aidj.room.RoomState;
import com.spotify.aidj.security.AuthUser;
import com.spotify.aidj.security.JwtService;
import com.spotify.aidj.service.AiDjService;
import com.spotify.aidj.service.ChatService;
import com.spotify.aidj.service.LoungeService;
import com.spotify.aidj.service.PresenceService;
import com.spotify.aidj.service.QueueService;
import com.spotify.aidj.service.SoundclashService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Real-time lounge socket. The browser authenticates with ?token=<access token>; the handshake
 * validates it before any room state is exposed. Every mutation delegates to the same services
 * as the REST API, so role checks cannot be bypassed by switching transports.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoungeWebSocketHandler implements WebSocketHandler {

    private static final String PREFIX = "/ws/lounges/";
    private static final Duration HEARTBEAT = Duration.ofSeconds(25);

    private final JwtService jwtService;
    private final LoungeService loungeService;
    private final PresenceService presenceService;
    private final ChatService chatService;
    private final QueueService queueService;
    private final SoundclashService soundclashService;
    private final AiDjService aiDjService;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        URI uri = session.getHandshakeInfo().getUri();
        String loungeId = extractLoungeId(uri);
        AuthUser user = authenticate(session, uri);
        if (loungeId == null || user == null) {
            return session.close(CloseStatus.POLICY_VIOLATION.withReason("unauthorized"));
        }
        return loungeService.getOrLoadRoom(loungeId)
                .flatMap(room -> loungeService.ensureMembership(room, user)
                        .then(Mono.defer(() -> runSession(session, room, user))))
                .onErrorResume(ApiException.class, ex -> {
                    log.info("Rejected WebSocket for lounge {} / {}: {}", loungeId, user.id(), ex.getMessage());
                    return session.close(CloseStatus.POLICY_VIOLATION.withReason(safeReason(ex.getCode())));
                })
                .onErrorResume(ex -> {
                    log.warn("WebSocket session failed for lounge {} / {}", loungeId, user.id(), ex);
                    return session.close(CloseStatus.SERVER_ERROR.withReason("internal_error"));
                });
    }

    private Mono<Void> runSession(WebSocketSession session, RoomState room, AuthUser user) {
        String connectionId = "ws_" + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
        WsRoomClient client = new WsRoomClient(connectionId, user, session, objectMapper);
        return presenceService.connect(room, client)
                .then(Mono.fromRunnable(() -> {
                    client.send("lounge.connected", Map.of(
                            "userId", user.id(),
                            "displayName", user.displayName(),
                            "role", user.role(),
                            "connectionId", connectionId
                    ));
                    client.send("lounge.state", room.snapshot(user));
                }))
                .then(chatService.history(room, 60)
                        .doOnNext(history -> client.send("lounge.chat.history", history))
                        .then())
                .then(Mono.defer(() -> {
                    Flux<String> outbound = Flux.merge(
                            client.outbound(),
                            Flux.interval(HEARTBEAT).map(tick -> client.pingFrame())
                    ).takeUntilOther(client.closed());
                    Mono<Void> send = session.send(outbound.map(session::textMessage));
                    Mono<Void> receive = session.receive()
                            .map(WebSocketMessage::getPayloadAsText)
                            .concatMap(text -> handleMessage(room, client, user, text))
                            .then();
                    return Mono.when(send, receive);
                }))
                .doFinally(signal -> presenceService.disconnect(room, connectionId)
                        .subscribe(
                                ignored -> {
                                },
                                error -> log.debug("Presence cleanup failed for {}: {}", connectionId, error.getMessage())
                        ));
    }

    private Mono<Void> handleMessage(RoomState room, WsRoomClient client, AuthUser user, String text) {
        JsonNode node;
        try {
            node = objectMapper.readTree(text);
        } catch (Exception ex) {
            client.send("error", error("invalid_message", "Frame is not valid JSON"));
            return Mono.empty();
        }
        JsonNode payload = node.has("payload") && node.get("payload").isObject()
                ? node.get("payload") : node;
        String type = node.path("type").asText(node.path("event").asText(""));

        try {
            return switch (type) {
                case "ping" -> {
                    Map<String, Object> pong = new LinkedHashMap<>();
                    pong.put("clientTs", payload.path("clientTs").asLong(0));
                    pong.put("serverTime", System.currentTimeMillis());
                    client.send("pong", pong);
                    yield Mono.empty();
                }
                case "chat.send" -> guard(client, Mono.fromRunnable(() ->
                        chatService.sendMessage(room, user, payload.path("body").asText(""))));
                case "chat.typing" -> {
                    chatService.typing(room, user, payload.path("typing").asBoolean(false));
                    yield Mono.empty();
                }
                case "chat.react" -> guard(client, chatService.react(room, user,
                        payload.path("messageId").asText(""), payload.path("emoji").asText("")));
                case "queue.add" -> guard(client, queueService.addTrack(room, user,
                        payload.path("trackId").asText("")));
                case "queue.vote" -> guard(client, Mono.fromRunnable(() ->
                        queueService.vote(room, user, payload.path("trackId").asText(""))));
                case "queue.promote" -> guard(client, Mono.fromRunnable(() ->
                        queueService.promote(room, user, payload.path("trackId").asText(""))));
                case "queue.remove" -> guard(client, Mono.fromRunnable(() ->
                        queueService.remove(room, user, payload.path("trackId").asText(""))));
                case "playback.advance" -> guard(client, queueService.advance(room, user, false));
                case "soundclash.submit" -> guard(client, soundclashService.submitCandidate(room, user,
                        payload.path("trackId").asText("")));
                case "soundclash.open" -> {
                    Double duration = payload.hasNonNull("durationSeconds")
                            ? payload.get("durationSeconds").asDouble() : null;
                    yield guard(client, soundclashService.open(room, user,
                            new AiDtos.SoundclashOpenRequest(duration, stringList(payload, "candidateTrackIds"))));
                }
                case "soundclash.vote" -> guard(client, soundclashService.vote(room, user,
                        payload.path("candidateTrackId").asText("")));
                case "soundclash.resolve" -> guard(client, soundclashService.resolve(room, user,
                        payload.path("winningTrackId").asText(null)));
                case "ai.ask" -> {
                    String question = payload.path("question").asText("");
                    String trackId = payload.path("trackId").asText(null);
                    yield guard(client, aiDjService.ask(room, question, trackId)
                            .doOnNext(answer -> chatService.postAiAnswer(room, question, answer)));
                }
                case "latency.report" -> {
                    long latency = payload.path("latencyMs").asLong(0);
                    client.setLatency(latency);
                    presenceService.updateLatency(room, user.id(), latency);
                    yield Mono.empty();
                }
                default -> {
                    client.send("error", error("unknown_event", "Unsupported event type: " + type));
                    yield Mono.empty();
                }
            };
        } catch (ApiException ex) {
            client.send("error", error(ex.getCode(), ex.getMessage()));
            return Mono.empty();
        } catch (Exception ex) {
            log.warn("WebSocket action {} failed for {}", type, user.id(), ex);
            client.send("error", error("internal_error", "Action failed"));
            return Mono.empty();
        }
    }

    private Mono<Void> guard(WsRoomClient client, Mono<?> action) {
        return action.then()
                .onErrorResume(ApiException.class, ex -> {
                    client.send("error", error(ex.getCode(), ex.getMessage()));
                    return Mono.empty();
                })
                .onErrorResume(ex -> {
                    log.warn("WebSocket action failed", ex);
                    client.send("error", error("internal_error", "Action failed"));
                    return Mono.empty();
                });
    }

    private static Map<String, String> error(String code, String message) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        return payload;
    }

    private static List<String> stringList(JsonNode payload, String field) {
        List<String> values = new ArrayList<>();
        JsonNode array = payload.get(field);
        if (array != null && array.isArray()) {
            array.forEach(item -> {
                if (item.isTextual() && !item.asText().isBlank()) {
                    values.add(item.asText());
                }
            });
        }
        return values;
    }

    private AuthUser authenticate(WebSocketSession session, URI uri) {
        String token = null;
        try {
            token = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("token");
        } catch (Exception ex) {
            log.debug("Could not parse handshake URI: {}", ex.getMessage());
        }
        if (token == null || token.isBlank()) {
            String header = session.getHandshakeInfo().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
            if (header != null && header.startsWith("Bearer ")) {
                token = header.substring(7);
            }
        }
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            return jwtService.parseAccessToken(token);
        } catch (Exception ex) {
            log.debug("WebSocket token rejected: {}", ex.getMessage());
            return null;
        }
    }

    private String extractLoungeId(URI uri) {
        String path = uri.getPath();
        if (path == null || !path.startsWith(PREFIX)) {
            return null;
        }
        String id = path.substring(PREFIX.length());
        if (id.isBlank() || id.contains("/")) {
            return null;
        }
        return URLDecoder.decode(id, StandardCharsets.UTF_8);
    }

    private static String safeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "rejected";
        }
        return reason.length() > 100 ? reason.substring(0, 100) : reason;
    }
}
