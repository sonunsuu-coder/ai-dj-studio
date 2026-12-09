package com.spotify.aidj;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end REST + WebSocket checks: authentication, role-based access control, queue locking,
 * real-time queue propagation latency, and AI segue latency. Runs against the seeded demo lounge.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RbacAndRealtimeIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .responseTimeout(Duration.ofSeconds(20))
                .build();
    }

    private WebTestClient.ResponseSpec post(String path, String token, Object body) {
        WebTestClient.RequestBodySpec request = client.post().uri(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.bodyValue(body);
        }
        return request.exchange();
    }

    private WebTestClient.ResponseSpec get(String path, String token) {
        WebTestClient.RequestHeadersSpec<?> request = client.get().uri(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return request.exchange();
    }

    private WebTestClient.ResponseSpec patch(String path, String token, Object body) {
        WebTestClient.RequestBodySpec request = client.patch().uri(path);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.bodyValue(body);
        }
        return request.exchange();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body(WebTestClient.ResponseSpec spec, HttpStatus expected) {
        EntityExchangeResult<Map> result = spec.expectStatus().isEqualTo(expected)
                .expectBody(Map.class)
                .returnResult();
        return result.getResponseBody();
    }

    private String login(String email, String password) {
        Map<String, Object> response = body(post("/api/v1/auth/login", null,
                Map.of("email", email, "password", password)), HttpStatus.OK);
        return (String) response.get("accessToken");
    }

    private String registerListener() {
        String email = "listener-" + System.nanoTime() + "@test.local";
        Map<String, Object> response = body(post("/api/v1/auth/register", null,
                Map.of("email", email, "displayName", "IT Listener", "password", "Password123!")),
                HttpStatus.CREATED);
        return (String) response.get("accessToken");
    }

    private String createTrack(String adminToken, String suffix) {
        Map<String, Object> response = body(post("/api/v1/admin/tracks", adminToken, Map.of(
                "title", "IT Track " + suffix,
                "artist", "Integration Test",
                "durationSeconds", 60,
                "bpm", 124.0,
                "camelotKey", "8A",
                "energy", 0.6,
                "valence", 0.5,
                "genre", "Test"
        )), HttpStatus.CREATED);
        return (String) response.get("id");
    }

    @Test
    @DisplayName("REST and WebSocket enforce roles, queue lock, and broadcast within the latency budget")
    void rbacAndRealtime() throws Exception {
        String listenerToken = registerListener();
        String hostToken = login("host@aidj.local", "Password123!");
        String adminToken = login("admin@aidj.local", "Admin123!");

        // Unauthenticated access is rejected before any room state is exposed.
        body(get("/api/v1/lounges/lg_demo/queue", null), HttpStatus.UNAUTHORIZED);

        // A fresh listener can join the seeded room.
        body(post("/api/v1/lounges/join", listenerToken, Map.of("inviteCode", "SP-DEMO")), HttpStatus.OK);

        // Admin-only catalog mutations are blocked for listeners.
        body(post("/api/v1/admin/tracks", listenerToken, Map.of(
                "title", "Nope", "artist", "Nope", "durationSeconds", 30,
                "bpm", 120.0, "camelotKey", "8A", "energy", 0.5, "valence", 0.5)),
                HttpStatus.FORBIDDEN);

        // Playback and role management are host/co-DJ actions.
        body(post("/api/v1/lounges/lg_demo/playback/advance", listenerToken, Map.of()), HttpStatus.FORBIDDEN);
        body(patch("/api/v1/lounges/lg_demo/roles", listenerToken,
                Map.of("userId", "u_listener1", "role", "CO_DJ")), HttpStatus.FORBIDDEN);
        body(patch("/api/v1/lounges/lg_demo/lock", listenerToken, Map.of("locked", true)), HttpStatus.FORBIDDEN);

        String firstTrack = createTrack(adminToken, "A" + System.nanoTime());
        body(post("/api/v1/lounges/lg_demo/queue", listenerToken, Map.of("trackId", firstTrack)), HttpStatus.OK);

        // Host lock blocks listener additions but not host additions.
        body(patch("/api/v1/lounges/lg_demo/lock", hostToken, Map.of("locked", true)), HttpStatus.OK);
        String lockedTrack = createTrack(adminToken, "B" + System.nanoTime());
        body(post("/api/v1/lounges/lg_demo/queue", listenerToken, Map.of("trackId", lockedTrack)), HttpStatus.FORBIDDEN);
        body(post("/api/v1/lounges/lg_demo/queue", hostToken, Map.of("trackId", lockedTrack)), HttpStatus.OK);
        body(patch("/api/v1/lounges/lg_demo/lock", hostToken, Map.of("locked", false)), HttpStatus.OK);

        // Real-time queue propagation: measure from send to the listener's update frame.
        List<String> realtimeTracks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            realtimeTracks.add(createTrack(adminToken, "RT" + i + "-" + System.nanoTime()));
        }
        List<Double> syncMillis = measureQueueSync(listenerToken, realtimeTracks);
        double median = percentile(syncMillis, 50);
        double p95 = percentile(syncMillis, 95);
        System.out.printf("Queue sync latency: %s ms (median %.2f, p95 %.2f)%n", syncMillis, median, p95);
        assertThat(median).as("median queue sync latency").isLessThan(100.0);
        assertThat(p95).as("p95 queue sync latency").isLessThan(150.0);

        // AI segue latency: 20 warm calls, report P95 against the 3s budget.
        List<Double> segueMillis = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            long start = System.nanoTime();
            body(post("/api/v1/lounges/lg_demo/ai/segue", hostToken, Map.of(
                    "currentTrackId", "t_glass",
                    "currentTs", 12.0,
                    "candidateTrackIds", List.of("t_neon", "t_concrete", "t_transit", "t_voltage", "t_chrome", "t_orbit"),
                    "currentSentimentScore", 0.3
            )), HttpStatus.OK);
            segueMillis.add((System.nanoTime() - start) / 1_000_000.0);
        }
        double segueP95 = percentile(segueMillis, 95);
        System.out.printf("AI segue latency: %s ms (p95 %.2f)%n", segueMillis, segueP95);
        assertThat(segueP95).as("AI segue p95 latency").isLessThan(3000.0);

        // The queue actually contains the last realtime track.
        Map<String, Object> queue = body(get("/api/v1/lounges/lg_demo/queue", hostToken), HttpStatus.OK);
        assertThat(queue).isNotNull();
        assertThat(queue.toString()).contains(realtimeTracks.get(realtimeTracks.size() - 1));
    }

    private List<Double> measureQueueSync(String token, List<String> trackIds) throws Exception {
        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        HttpClient httpClient = HttpClient.newHttpClient();
        WebSocket socket = httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URI.create("ws://localhost:" + port + "/ws/lounges/lg_demo?token="
                        + URLEncoder.encode(token, StandardCharsets.UTF_8)), new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket webSocket) {
                        webSocket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        frames.add(data.toString());
                        webSocket.request(1);
                        return null;
                    }
                })
                .get(10, TimeUnit.SECONDS);

        try {
            JsonNode state = waitForEvent(frames, "lounge.state", null, 8000);
            assertThat(state).as("initial lounge.state frame").isNotNull();

            List<Double> latencies = new ArrayList<>();
            for (String trackId : trackIds) {
                // Drain any frames that belong to earlier broadcasts.
                frames.clear();
                long start = System.nanoTime();
                socket.sendText("{\"type\":\"queue.add\",\"payload\":{\"trackId\":\"" + trackId + "\"}}", true)
                        .get(5, TimeUnit.SECONDS);
                JsonNode update = waitForEvent(frames, "lounge.queue.update", trackId, 5000);
                long elapsed = System.nanoTime() - start;
                assertThat(update).as("queue.update for " + trackId).isNotNull();
                assertThat(update.path("data").path("queue").toString()).contains(trackId);
                latencies.add(elapsed / 1_000_000.0);
            }
            return latencies;
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
    }

    private JsonNode waitForEvent(BlockingQueue<String> frames, String event, String trackId, long timeoutMillis)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            String frame = frames.poll(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            if (frame == null) {
                break;
            }
            JsonNode node = objectMapper.readTree(frame);
            if (!event.equals(node.path("event").asText())) {
                continue;
            }
            if (trackId == null || node.path("data").path("queue").toString().contains(trackId)) {
                return node;
            }
        }
        return null;
    }

    private static double percentile(List<Double> values, double percentile) {
        if (values.isEmpty()) {
            return Double.MAX_VALUE;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = (int) Math.ceil((percentile / 100.0) * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, index)));
    }
}
