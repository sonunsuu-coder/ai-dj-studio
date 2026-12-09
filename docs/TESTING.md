# Testing Strategy

## Goals

The test suite verifies the four acceptance areas that cannot be checked by reading the UI alone:

1. **Safety of the segue rules** — no transition may violate BPM or Camelot constraints.
2. **Queue correctness under concurrency** — voting, promotion, removal, locking, and duplicate
   guards must remain consistent.
3. **Measured quality** — sentiment accuracy and recommendation Precision@5.
4. **Authorization and real-time latency** — REST and WebSocket must enforce the same roles, and
   queue updates must reach clients inside the budget.

## Running the suite

```powershell
cd backend
.\mvnw.cmd test
```

On a machine without Maven installed, use the wrapper as shown. Reports land in
`backend/target/surefire-reports/`. To run one class:

```powershell
.\mvnw.cmd test "-Dtest=SentimentServiceTest"
```

The tests use [`application-test.yml`](../backend/src/test/resources/application-test.yml):

- in-memory H2 (`r2dbc:h2:mem:///aidjtest`) with `DB_CLOSE_DELAY=-1`
- random server port, so tests never collide with a running demo
- `app.seed.enabled=true` for deterministic demo fixtures
- `app.playback.auto-advance=false` and a 5 s tick, so the scheduler cannot race assertions
- a separate test media directory under `target/`

`AiDjStudioApplicationTests` is annotated with `@ActiveProfiles("test")`, so it does not open the
developer's file-backed H2 database.

## Coverage matrix

| Requirement | Test class | Cases | Evidence |
| :--- | :--- | ---: | :--- |
| Sentiment accuracy ≥ 85% | `SentimentServiceTest` | 5 | 75 labeled examples, 100% correct |
| Negation / intensifiers / emoji | `SentimentServiceTest` | included | Polarity and magnitude assertions |
| Precision@5 ≥ 0.60 | `RecommendationEngineTest` | 4 | 0.80 on the labeled scenario |
| Ranking quality / cold start | `RecommendationEngineTest` | included | Harmonic neighbours outrank distant genres |
| BPM ±8% or half/double-time | `AcousticMatcherTest` | 11 | Boundary, half-time, double-time, rejection |
| Camelot same/relative/adjacent | `AcousticMatcherTest` | included | Adjacent wrap `12 → 1`, clash rejection |
| Energy/sentiment/recency ranking | `AcousticMatcherTest` | included | Weighted score assertions |
| Queue append + stable positions | `QueueStateMachineTest` | 8 | 1000-step positions, version bump |
| Duplicate/playing guards | `QueueStateMachineTest` | included | Conflicts raised |
| Vote ordering / promote / remove | `QueueStateMachineTest` | included | Deterministic reorder |
| Lock + role enforcement | `QueueStateMachineTest` | included | Listener blocked, host allowed |
| Non-member rejection | `QueueStateMachineTest` | included | `forbidden` |
| Concurrent votes | `QueueStateMachineTest` | included | 32 parallel voters, consistent count |
| REST RBAC + queue lock | `RbacAndRealtimeIntegrationTest` | 1 (long scenario) | 401/403 checks, host bypass |
| WebSocket RBAC + propagation | `RbacAndRealtimeIntegrationTest` | included | Frame-level assertions |
| Queue sync latency | `RbacAndRealtimeIntegrationTest` | 5 samples | median < 100 ms asserted |
| AI segue latency | `RbacAndRealtimeIntegrationTest` | 20 samples | P95 < 3000 ms asserted |
| Application context | `AiDjStudioApplicationTests` | 1 | Full wiring, schema, seed |

**Total: 30 tests, 0 failures, 0 errors, 0 skipped** in the recorded run.

## What each class does

### `SentimentServiceTest`

Contains a hand-labeled set of 75 short chat messages balanced across positive, negative, and
neutral classes, including slang, emoji, negation, and intensifiers. The accuracy test asserts
`correct / 75 >= 0.85`. Additional tests assert that “not good” flips polarity, “really” increases
magnitude, emoji contribute, and blank input is neutral.

The current lexicon is intentionally small and deterministic. It is evaluated on its own labeled
set, which is appropriate for a demo but not a claim of general-purpose sentiment quality. See
`docs/RETROSPECTIVE.md` for the limitation.

### `RecommendationEngineTest`

Builds synthetic interactions for a listener, evaluates top-5 recommendations against a relevant
set, and asserts Precision@5 ≥ 0.6. The observed value is **0.80**. Other cases verify that unseen
harmonic neighbours outrank distant genres/already-seen tracks, that the taste profile reflects
weighted history, and that a cold-start user still receives deterministic results.

### `AcousticMatcherTest`

Covers each hard rule independently:

- same key inside the BPM window is valid;
- relative key (same number, opposite letter) is valid;
- adjacent keys wrap correctly (`12A ↔ 1A`);
- a Camelot clash is rejected even when tempo matches;
- BPM outside ±8% is rejected; exactly 8% is accepted;
- half-time (`62` vs `124`) and double-time (`248` vs `124`) are accepted;
- ranking filters invalid candidates and prefers harmonic + energy fit;
- recency penalties apply;
- positive sentiment raises target energy;
- null inputs are never valid.

### `QueueStateMachineTest`

Exercises the queue as a state machine rather than through HTTP:

- append uses stable 1000-step positions and increments the room version;
- duplicate entries and the currently playing track are rejected;
- votes reorder by count then original position;
- promote moves to the front and renumbers;
- remove clears the entry and its votes;
- listeners cannot promote/remove/mutate after lock;
- non-members are rejected;
- 32 concurrent voters produce a consistent count (no lost updates).

### `RbacAndRealtimeIntegrationTest`

A full-stack scenario over a random port:

1. unauthenticated queue read → `401`;
2. listener joins `SP-DEMO`;
3. listener cannot create catalog tracks (`403`);
4. listener cannot advance playback, change roles, or lock the room (`403`);
5. listener can add a track while unlocked (`200`);
6. host locks; listener add → `403`; host add still succeeds;
7. five WebSocket `queue.add` frames are timed from send to `lounge.queue.update`;
8. twenty AI segue requests are timed;
9. final queue asserts the last added track is present.

The queue-sync assertion is deliberately two-sided: **median < 100 ms** (the PRD target) and
**P95 < 150 ms** (headroom against CI jitter). The production P95 in the recorded run is far below
both. The AI segue assertion is P95 < 3000 ms, matching the PRD.

## Reading the metrics

The integration test prints measurements to the console:

```text
Queue sync latency: [12.8195, 6.4957, 5.0807, 8.2765, 7.0317] ms (median 7.03, p95 12.82)
AI segue latency: [62.9565, 26.637, ...] ms (p95 59.93)
Sentiment accuracy: 1.0000 (75/75)
Recommendation Precision@5: 0.80
```

These numbers are environment-dependent. See [PERFORMANCE.md](PERFORMANCE.md) for methodology and
the latest recorded values.

## Determinism and flakiness controls

- Random server port avoids port conflicts.
- Auto-advance is disabled in tests.
- Each test class gets a fresh in-memory database; seed data is idempotent.
- The WebSocket test drains frames between samples to avoid matching stale broadcasts.
- Integration-test tracks use `System.nanoTime()` suffixes to avoid ID/unique collisions between
  runs.
- Latency assertions are generous relative to observed values, so they catch regressions without
  failing on scheduler noise.

## Suggested CI pipeline

```yaml
# Pseudocode; any CI runner with JDK 21 works.
steps:
  - run: cd frontend && npm ci && npm run build
  - run: cd backend && ./mvnw test
  - run: cd backend && ./mvnw package -DskipTests
```

On Linux use `./mvnw`; on Windows use `.\mvnw.cmd`.

## Adding tests

- Put pure-engine tests in `backend/src/test/java/com/spotify/aidj/service/`.
- Use `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@ActiveProfiles("test")` for integration
  tests.
- Never point tests at `backend/data/aidj.mv.db`; keep the test profile in-memory.
- If you add a table, update `schema.sql` and the `@Version` block, then add a persistence or
  integration assertion.
- If you change a segue rule, add both an acceptance and a rejection case at the boundary.
