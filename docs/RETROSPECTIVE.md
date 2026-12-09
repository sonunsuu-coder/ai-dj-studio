# Retrospective & Deviations

## Outcome

Track A was delivered as a working, demoable full-stack application rather than a slideware PRD.
The final state includes a reactive Spring Boot service, a React SPA, 30 passing automated tests,
seeded synthetic data and audio, browser evidence, performance measurements, and this
documentation set.

| Acceptance criterion | Target | Result | Status |
| :--- | :--- | :--- | :--- |
| Sentiment accuracy | ≥ 85% | 100% (75/75) | Pass |
| Recommendation Precision@5 | ≥ 0.60 | 0.80 | Pass |
| Queue synchronization | < 100 ms | median 7.03 ms, P95 12.82 ms | Pass |
| AI transition P95 | < 3 s | P95 59.93 ms | Pass |
| Hard segue constraints | BPM ±8% or half/double-time; Camelot same/relative/adjacent | Enforced before ranking and covered by 11 tests | Pass |
| RBAC across REST + WebSocket | Four roles, server-side | Verified with 401/403 integration checks | Pass |
| Works without licensed music | Synthetic audio acceptable | Deterministic 22,050 Hz WAVs generated at startup | Pass |
| Secrets via environment | No committed secrets | `JWT_SECRET`, DB, and AI keys are env-only | Pass |

## Delivered scope

- Authentication: register, login, refresh, logout, `/me`; BCrypt; JWT access + rotating refresh.
- Lounges: create, join by invite, live state, start/end, lock, role changes, host transfer,
  mute/remove, host failover.
- Queue: add, vote, promote, remove, stable positions, duplicates/playing guards, 50-item cap,
  lock enforcement, optimistic versioning.
- Playback: generated audio, progress, manual advance, optional auto-advance with outro window.
- AI DJ: hard-filtered harmonic/tempo matching, sentiment-aware energy target, recency penalty,
  transition script with citations.
- Grounded Q&A: retrieval over authored timeline events with explicit decline when unsupported.
- Chat: history, message sentiment, emoji reactions, typing, rolling room sentiment.
- Soundclash: candidate submission, timed voting, resolution, winner enqueue.
- Recommendations: taste profile, hybrid content + collaborative ranking, dashboard/history.
- Admin: catalog CRUD, timeline metadata, synthetic audio generation, multipart upload.
- Frontend: responsive dark UI, one-click demo login, role-aware controls, reconnect logic,
  live latency probe, analytics modal, admin catalog.
- Ops/docs: H2 and PostgreSQL paths, Docker Compose, schema, API reference, tests, performance
  methodology, demo script, screenshots, this retrospective.

## Deviations from the original plan

Each deviation is intentional and documented with its trade-off.

### 1. H2 is the default database; PostgreSQL is a profile

**Plan:** PostgreSQL as the primary store.

**Delivered:** file-backed H2 in PostgreSQL mode by default, with a `postgres` profile and Docker
Compose for PostgreSQL 16.

**Why:** the evaluator should be able to run the project with only a JDK. Requiring Docker for a
first run adds friction and failure modes unrelated to the product.

**Trade-off:** H2 is not the production target. The schema is written in portable SQL and the
PostgreSQL path was exercised successfully on port 5433, but H2-specific behavior could mask a
difference. The PostgreSQL profile is the recommended path for anything beyond a demo.

### 2. Authoritative room state is in memory, with batched persistence

**Plan:** database-backed queue and playback state.

**Delivered:** `RoomState` is the live authority; `PersistenceBuffer` flushes queue events and
snapshots in batches. The database supports restart recovery and analytics.

**Why:** the <100 ms queue-sync budget and the need for atomic in-room ordering are much easier to
guarantee without a database round-trip on every vote. It also matches how real-time collaboration
systems separate the hot path from durable history.

**Trade-off:** a single process owns a room. Horizontal scaling would need a shared room
coordinator (Redis pub/sub, a partitioned actor system, or sticky sessions). A crash can lose the
last unflushed batch. This is called out as future work rather than hidden.

### 3. Template/retrieval generation is the default AI

**Plan:** an LLM-backed DJ and Q&A.

**Delivered:** deterministic template generation grounded in authored metadata. An
OpenAI-compatible provider can be enabled with `AI_PROVIDER`, `AI_BASE_URL`, `AI_MODEL`, and
`AI_API_KEY`.

**Why:** a demo must work offline, deterministically, and without sending data to a third party.
The grounded template path also makes citation behavior auditable and keeps the P95 far below 3 s.

**Trade-off:** the prose is less varied than an LLM. The optional provider path is not covered by
the default automated tests because it depends on an external service.

### 4. Sentiment is a transparent lexicon, not a trained model

**Plan:** sentiment accuracy ≥85% on a labeled set.

**Delivered:** a small lexicon with negation, intensifier, and emoji handling; 100% on the
project's 75-example set.

**Why:** explainability and offline determinism. Every score can be traced to terms.

**Trade-off:** the labeled set is authored for this domain and is not a general benchmark. 100% on
75 examples should not be read as state-of-the-art sentiment. Sarcasm, code-switching, and unseen
slang will underperform. A production system should evaluate against a larger, independently
labeled corpus and consider a transformer classifier.

### 5. Recommendations use metadata, not audio embeddings

**Plan:** content-aware recommendations.

**Delivered:** content similarity over BPM, Camelot key, energy, valence, and genre, blended 60/40
with item-item collaborative co-listening. Precision@5 = 0.80 on the labeled scenario.

**Why:** no licensed audio or large interaction corpus is available, and metadata is enough to
demonstrate the ranking behavior.

**Trade-off:** no timbral or lyrical understanding. The collaborative signal is synthetic and
small. A real system would add audio embeddings and online evaluation.

### 6. Synthetic audio instead of licensed recordings

**Plan:** generated/synthetic audio acceptable.

**Delivered:** deterministic 48-second WAVs per seeded track at 22,050 Hz, 16-bit mono, generated
by `MediaService`; uploads supported for user-provided royalty-free audio.

**Why:** avoids licensing and keeps the repo self-contained.

**Trade-off:** the audio is a test tone, not musically meaningful. Playback, progress, and segue
timing are demonstrable, but the experience is not a real DJ set.

### 7. Spring Boot 3.5.16 / Java 21 target on JDK 25

**Plan:** current Spring Boot.

**Delivered:** 3.5.16 pinned, Java 21 bytecode, verified on JDK 25.

**Why:** newer Spring Boot lines can change Jackson 2 / Spring Security 6 APIs used here. Pinning
keeps the build reproducible while remaining recent.

**Trade-off:** not the absolute latest framework line. Upgrading later should be a deliberate,
tested change.

### 8. Auto-advance disabled during manual demos

**Plan:** automatic playback.

**Delivered:** auto-advance is implemented and enabled by default, but the demo script sets
`AUTO_ADVANCE=false` so the room does not move while the presenter talks.

**Trade-off:** none for the product; it is an operational choice. Automated tests also disable it
for determinism.

### 9. Demo-grade security posture

**Plan:** secrets from environment; RBAC.

**Delivered:** those requirements are met, plus BCrypt, hashed refresh tokens, input sanitization,
and transport-independent authorization.

**Trade-off:** there is no email verification, password reset, MFA, rate limiting, audit export, or
CSRF token (the API is stateless and the SPA uses bearer tokens). Seed credentials are published
for evaluation. These are documented as demo constraints, not production claims.

### 10. Timeline compression

**Plan:** four-week delivery.

**Delivered:** the work was compressed into an intensive build with documentation and evidence
produced alongside the code. The four-week structure was retained as the planning frame rather than
a literal calendar log.

**Trade-off:** less time for independent usability testing and load testing than a full four-week
cycle would allow. Those are the top follow-ups.

## What went well

- **Hard constraints before ranking.** Filtering invalid segues first made the AI behavior easy to
  reason about and test. No scoring weight can accidentally select a Camelot clash.
- **One service layer for REST and WebSocket.** Switching transport cannot bypass RBAC. The
  integration test proves the important cases.
- **Pure engines.** `AcousticMatcher`, `SentimentService`, `RecommendationEngine`, and
  `HostFailoverPolicy` are deterministic and fast to test without Spring or a database.
- **In-memory room state.** It delivered the latency budget with room to spare and simplified
  concurrency (single writer per room, versioned snapshots).
- **Evidence-driven documentation.** Metrics in the docs come from actual test output, and the
  screenshots cover every major role and feature.

## What was harder than expected

- **R2DBC inserts with client-assigned IDs.** Spring Data R2DBC treats a non-null `@Version` as an
  existing row. The fix was nullable version columns plus explicit inserts; this is now documented
  in `docs/SCHEMA.md` so it is not reintroduced.
- **RBAC error mapping.** Early versions returned the wrong status for role failures and allowed a
  queue-lock bypass. The integration test now asserts 401/403 and the host bypass explicitly.
- **Reactive WebSocket backpressure.** Broadcasts from concurrent mutations could interleave
  frames. A per-client unicast sink with a single subscriber solved serialization.
- **Frontend/backend role drift.** The SPA initially showed host controls to listeners. The UI now
  derives controls from `canControl`, and the server remains the real enforcement point.
- **Demo data drift.** Capturing screenshots created real interactions in the dev database. The
  reset procedure is documented; the tests use an isolated in-memory database.

## Metrics that mattered

| Metric | Why it mattered |
| :--- | :--- |
| Queue P95 | The core real-time promise; a slow queue makes collaboration feel broken |
| AI segue P95 | The AI must be fast enough to feel like a live decision, not a batch job |
| Sentiment accuracy | Prevents the energy curve from reacting to noise |
| Precision@5 | Prevents recommendations from looking random |
| Test count / failure count | A quick signal that the invariants still hold after changes |

## Risks and limitations

1. **Single-process room ownership** — no horizontal scale or crash-safe hot state.
2. **Synthetic evaluation data** — sentiment and recommendation numbers are domain-specific.
3. **No licensed audio** — timing and behavior are real; the listening experience is not.
4. **Template AI by default** — less natural language variety than an LLM.
5. **Demo credentials and permissive defaults** — must be replaced before any exposure.
6. **No load test** — the latency numbers are local and low-concurrency.
7. **No end-to-end browser automation** — evidence is captured manually; Reactor/HTTP/WS paths
   are covered by integration tests, but the SPA is not in CI.

## Next steps (priority order)

1. Add Playwright/Cypress smoke tests for login → join → queue → segue → Soundclash.
2. Load-test many rooms and sockets; measure fan-out and persistence-buffer behavior.
3. Add a shared room coordinator and sticky routing for multi-instance deployment.
4. Replace the lexicon with a calibrated model and a larger, independently labeled test set.
5. Add audio embeddings and online recommendation evaluation.
6. Harden auth: email verification, password reset, MFA, rate limiting, token rotation alarms.
7. Add observability: room-level metrics, tracing across REST/WS/persistence, alerting on P95.
8. Make the optional LLM provider a tested, rate-limited adapter with prompt-injection defenses.
9. Add accessibility and mobile usability passes with real users.
10. Automate database migrations (Flyway/Liquibase) instead of startup schema initialization.

## Final reflection

The project met its quantitative targets with substantial headroom and, more importantly, made the
constraints explicit and testable. The biggest engineering win was not a clever algorithm; it was
separating the authoritative hot path (in-memory room state) from durable history, then enforcing
the same rules at every transport. The biggest remaining gap is scale: the current design is
excellent for a single-room demo and intentionally honest about what it would take to serve many
rooms reliably.
