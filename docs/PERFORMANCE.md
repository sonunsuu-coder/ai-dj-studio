# Performance Measurements

## Summary

| Metric | PRD target | Latest recorded | Headroom |
| :--- | :--- | :--- | :--- |
| Queue synchronization latency (median) | < 100 ms | **7.03 ms** | ~14× |
| Queue synchronization latency (P95) | < 100 ms | **12.82 ms** | ~8× |
| AI transition latency (P95) | < 3,000 ms | **59.93 ms** | ~50× |
| Sentiment accuracy | ≥ 85% | **100% (75/75)** | +15 pts |
| Recommendation Precision@5 | ≥ 0.60 | **0.80** | +0.20 |

These are local, single-process measurements intended to verify the architecture meets the budget
with large margin, not production capacity numbers.

## Test environment

| Item | Value |
| :--- | :--- |
| OS | Windows 11 |
| CPU / RAM | Developer laptop; no CPU pinning or isolated benchmark host |
| JDK | 25 (`C:\Program Files\Java\jdk-25.0.5.0.2`) |
| Runtime | Spring Boot 3.5.16, WebFlux/Netty, R2DBC |
| Database | In-memory H2 (PostgreSQL mode), same machine |
| Network | Loopback only |
| Load | One host + one listener; 5 queue writes; 20 segue decisions |
| Seed | 8 tracks, 8 users, one demo lounge |

## Methodology

Both measurements come from
[`RbacAndRealtimeIntegrationTest`](../backend/src/test/java/com/spotify/aidj/RbacAndRealtimeIntegrationTest.java),
which starts the real application on a random port and talks to it over HTTP and WebSocket.

### Queue synchronization

1. Log in as a listener and open `/ws/lounges/lg_demo?token=...`.
2. Wait for the initial `lounge.state` frame.
3. For five tracks:
   - drain previously queued frames;
   - record `t0 = System.nanoTime()`;
   - send `{ "type": "queue.add", "payload": { "trackId": ... } }`;
   - wait for the matching `lounge.queue.update` frame containing that track ID;
   - record `t1 = System.nanoTime()`.
4. Report the median and P95 of `(t1 - t0) / 1,000,000` ms.

This measures the full path: WebSocket frame decode → membership/lock checks → in-memory queue
mutation → persistence buffer enqueue → broadcast serialization → client frame receipt. It
intentionally includes the database write enqueue but not the asynchronous flush, because the
versioned snapshot is authoritative.

### AI transition

1. Authenticate as the host.
2. Warm the path by logging in and issuing the earlier segue requests.
3. Issue 20 `POST /api/v1/lounges/lg_demo/ai/segue` calls with the same candidate set and a
   sentiment score of `0.3`.
4. Time each request end to end and report P95.

The measured path includes candidate retrieval, hard filters, ranking, transition-script
generation, and JSON serialization. With the default `template` provider there is no external
network call; an optional LLM provider would add its own latency and is outside this budget.

## Latest recorded run

From `docs/evidence/test-output.txt` (final local test run, 2026-12-09):

```text
Queue sync latency: [12.8195, 6.4957, 5.0807, 8.2765, 7.0317] ms (median 7.03, p95 12.82)
AI segue latency: [62.9565, 26.637, 24.0781, 24.634, 24.4916, 23.2416, 22.8586, 23.0404,
                   24.4891, 22.3414, 21.8619, 25.4234, 22.2988, 29.1109, 37.1316, 59.9339,
                   38.043, 37.567, 24.6411, 25.5807] ms (p95 59.93)
```

Earlier recorded runs produced 4.63 ms / 8.47 ms / 52.99 ms (queue median / queue P95 / AI P95),
5.99 ms / 18.16 ms / 61.20 ms, and 8.83 ms / 17.65 ms / 66.65 ms. The variation is normal for a
developer machine and still leaves an order of magnitude of headroom.

## Why the numbers are low

- **No network hop**: the browser, server, and database are on the same host.
- **In-memory authority**: queue mutations are applied to `RoomState` under a short lock and
  broadcast immediately; persistence is batched by `PersistenceBuffer` off the hot path.
- **Deterministic local AI**: the default generator is a template/retrieval path over a handful of
  rows, not a remote model call.
- **Small fixtures**: 8 tracks and a one-room session. Ranking is trivial at this scale.
- **Warm JVM**: the 20 segue calls follow earlier requests, so JIT compilation is already active.

## What is not measured

- Sustained multi-room load, thousands of concurrent sockets, or fan-out broadcast cost.
- PostgreSQL network latency or connection-pool contention.
- True audio streaming throughput (the demo serves short generated WAVs over HTTP).
- External LLM latency when `AI_PROVIDER` is configured.
- Long-run memory growth of the room registry and persistence buffer.
- Browser rendering cost on low-end devices.

These are the right next benchmarks before claiming production capacity. The current results
validate the design against the PRD budget, not scale.

## Reproducing

```powershell
cd backend
.\mvnw.cmd test "-Dtest=RbacAndRealtimeIntegrationTest"
```

Look for the two `latency:` lines in the console or in
`backend/target/surefire-reports/`. Results will vary with machine load; close other JVM-heavy
applications for a cleaner sample. If you need a repeatable benchmark, run the test several times
and report the median of the run-level P95s rather than a single sample.

## Interpreting regressions

| Symptom | Likely cause |
| :--- | :--- |
| Queue P95 jumps above ~100 ms | broadcast fan-out, lock contention, or synchronous persistence added to the hot path |
| Segue P95 jumps above ~500 ms | database round-trip added to ranking, or a remote LLM provider enabled |
| Sentiment accuracy drops | lexicon/threshold change; re-run the labeled test |
| Precision@5 drops | weight change in `RecommendationEngine` or seed interaction data |
| High variance only in CI | shared runner CPU; increase sample count, not product code |
