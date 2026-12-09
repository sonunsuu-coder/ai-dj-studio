# AI DJ Studio — Product Requirements & Architecture

## 1. Executive summary

**AI DJ Studio** is a collaborative live-streaming DJ console where a crowd shapes the queue and
vibe in real time while an automated, sentiment-aware AI DJ guarantees harmonically and
rhythmically safe transitions.

Track A deliverable: a full-stack application with a reactive Java/Spring Boot backend
(WebFlux, R2DBC, WebSockets), a responsive React SPA, automated tests, seed data, synthetic audio,
performance evidence, and documentation.

## 2. Personas and roles

| Role | Intent | Key capabilities |
| :--- | :--- | :--- |
| **Listener** | Shape the room | Join, chat, react, add/vote queue tracks, submit Soundclash candidates, vote, ask the AI DJ |
| **Co-DJ** | Help run the set | All listener actions + advance playback, promote/remove queue items, open/resolve battles, mute, view analytics |
| **Host** | Own the session | All Co-DJ actions + start/end, lock queue, change roles, transfer host, remove participants |
| **Admin** | Operate the catalog | Manage tracks and timeline metadata, upload audio; bypass room membership for support |

Authorization is enforced server-side on **both** REST and WebSocket. Hiding controls in the SPA is
a UX convenience, never the security boundary.

## 3. Product requirements

### 3.1 Authentication and identity

- Register, log in, refresh, log out, and fetch the current user.
- JWT access tokens (30 min default) and rotating refresh tokens (7 days), stored hashed.
- BCrypt password hashing; no plaintext credentials.
- One-click demo accounts for evaluation.

### 3.2 Lounges and presence

- Create a lounge with a seed track, vibe profile, participant cap, BPM tolerance, Soundclash flag,
  and AI verbosity.
- Join by short invite code; reject ended, locked, full, or removed membership states.
- Live participant presence, connection status, latency, mute state, and role.
- Host failover: promote the earliest-joined connected Co-DJ, otherwise freeze host-only actions.
- Start/end, lock/unlock queue additions, transfer host, promote/demote, mute, remove.

### 3.3 Queue and playback

- Authoritative queue with add, vote, promote, remove, and advance.
- One vote per member per entry; ordering by vote count then original position.
- Reject duplicates, the currently playing track, and additions over 50 items.
- Stable 1000-step positions to avoid full renumbering.
- Queue locking blocks listener additions while preserving host/Co-DJ control.
- Generated audio playback with progress, manual advance, and optional auto-advance at the outro
  window.
- Versioned snapshots and optimistic locking for recovery.

### 3.4 Acoustic segue rules (hard constraints)

A candidate is eligible only if **both** hold:

1. **Tempo:** within ±8% of the current BPM, or a clean half-time / double-time multiple.
2. **Harmony:** Camelot key is identical, relative (same number, opposite letter), or adjacent
   (same letter, wrapping 12↔1). Clashes are never eligible.

Eligible candidates are ranked by:

```text
score = 0.50 × harmonic closeness
      + 0.30 × energy-curve fit
      + 0.20 × recency
```

The target energy is `clamp(current.energy + 0.25 × sentimentScore, 0.05, 1.0)`, so a positive room
lifts the set and a negative room cools it. Recently played tracks are penalized within a
10-track window.

### 3.5 AI DJ and grounded Q&A

- Given a current track, candidate IDs, and the current sentiment, return the best valid segue plus
  an explainable reason: BPM delta, tempo relation, Camelot relation, energy fit, recency, total.
- Generate a transition script that cites authored metadata.
- Answer listener questions only from indexed timeline entries (`sample_credit`, `artist_bio`,
  `trivia`, `glossary`) and the acoustic profile.
- If retrieval finds nothing relevant, return `grounded=false`, no citations, and an explicit
  decline. **Do not fabricate track lore.**
- Default provider is a deterministic template; an OpenAI-compatible provider is optional.

### 3.6 Chat and sentiment

- Room chat with history, typing indicators, emoji reactions, and AI/system messages.
- Per-message sentiment score and bucket.
- Rolling 60-second room sentiment with positive/negative share and sample size.
- Sentiment influences the AI's energy target, not the hard segue constraints.
- Mute/remove moderation.

### 3.7 Soundclash

- Members submit up to four candidate tracks; the current track cannot compete.
- Host/Co-DJ opens a timed battle (5–600 s); each member gets one vote and may change it.
- Resolution picks the requested winner or the vote leader, promotes it into the queue, and
  broadcasts the result.

### 3.8 Recommendations and analytics

- Taste profile from listening interactions (BPM range, preferred keys, energy, valence, genres).
- Hybrid recommendations: 60% content similarity, 40% item-item collaborative co-listening;
  already-seen tracks are damped.
- Dashboard: active/hosted rooms, history, taste, top recommendations.
- Session analytics: peak participants, chat, votes, segues, battles, AI questions, average
  sentiment, and a sentiment timeline.

### 3.9 Catalog and media

- Admin CRUD for tracks with validated BPM (20–300), Camelot key, energy/valence (0–1), genre, and
  timeline facts.
- Deterministic synthetic WAV generation at startup, so no licensed music is required.
- Multipart audio upload for generated or royalty-free files.
- `/media/**` served by the backend with cache-friendly headers.

## 4. Non-functional requirements

| Area | Requirement |
| :--- | :--- |
| Sentiment accuracy | ≥ 85% on the project labeled set |
| Recommendation quality | Precision@5 ≥ 0.60 |
| Queue synchronization | median and P95 < 100 ms |
| AI transition latency | P95 < 3 s |
| Transport parity | REST and WebSocket enforce identical authorization |
| Secrets | environment variables only; no committed credentials |
| Portability | H2 default; PostgreSQL 16 profile with Docker Compose |
| Accessibility/responsiveness | usable from desktop to narrow mobile widths; keyboard-focusable controls |
| Evidence | automated tests, screenshots, measured performance, docs |

## 5. Architecture

```mermaid
flowchart LR
  SPA[React 18 + Vite SPA] -->|REST /api/v1| API[WebFlux controllers]
  SPA <-->|WebSocket /ws/lounges/{id}| WS[LoungeWebSocketHandler]
  API --> SVC[Services: queue, lounge, chat, AI, soundclash, analytics]
  WS --> SVC
  SVC --> ROOM[(RoomState<br/>authoritative live state)]
  SVC --> BUF[PersistenceBuffer]
  BUF --> DB[(H2 / PostgreSQL 16)]
  SVC --> RAG[RAG + AcousticMatcher + Sentiment]
  SVC --> MEDIA[Synthetic WAVs / uploads]
```

### Backend stack

- Java 21 bytecode, verified on JDK 25; Spring Boot 3.5.16 (pinned for Jackson 2 / Security 6 API
  stability).
- Spring WebFlux on Netty; Spring Data R2DBC.
- H2 file database in PostgreSQL mode by default; PostgreSQL 16 via the `postgres` profile.
- Stateless JWT security, BCrypt, reactive filter chain, method-level admin checks.
- WebSocket with per-client unicast sinks, 25 s heartbeats, reconnect/backoff on the client.

### Frontend stack

- React 18, Vite 6, React Router `HashRouter`.
- Custom responsive dark design system; neon status, equalizers, sentiment meters.
- Production bundle served by Spring Boot (dev: Vite proxy to port 8081).

### Data model

Thirteen tables: `users`, `tracks`, `track_timeline_events`, `dj_lounges`, `lounge_members`,
`queue_entries`, `soundclash_battles`, `soundclash_candidates`, `chat_messages`, `chat_reactions`,
`interactions`, `queue_events`, and `refresh_tokens`. See [SCHEMA.md](SCHEMA.md) for the ER diagram
and column-level notes.

## 6. Acceptance results

Verified by `backend/src/test` on 2026-12-09:

| Requirement | Target | Result | Status |
| :--- | :--- | :--- | :--- |
| Sentiment accuracy | ≥ 85% | **100% (75/75)** | Pass |
| Recommendation Precision@5 | ≥ 0.60 | **0.80** | Pass |
| Queue sync latency | < 100 ms | median **7.03 ms**, P95 **12.82 ms** | Pass |
| AI segue latency | P95 < 3 s | P95 **59.93 ms** | Pass |
| Hard segue constraints | ±8% or half/double-time; Camelot same/relative/adjacent | 11 boundary tests | Pass |
| RBAC | four roles over REST + WS | 401/403 integration checks | Pass |
| Test suite | all green | **30 tests, 0 failures** | Pass |

Methodology and caveats: [TESTING.md](TESTING.md), [PERFORMANCE.md](PERFORMANCE.md).

## 7. Evidence

Eleven browser screenshots are in [`docs/evidence/`](evidence/):

| File | Scene |
| :--- | :--- |
| `01-login.jpeg` | One-click demo login |
| `02-host-dashboard.jpeg` | Host dashboard, rooms, taste recommendations |
| `03-lounge-console.jpeg` | Live lounge console |
| `04-grounded-ai-qa.jpeg` | Grounded Q&A with citations |
| `05-lounge-live.jpeg` | Chat, queue, sentiment in action |
| `06-soundclash-live.jpeg` | Soundclash voting |
| `07-session-analytics.jpeg` | Session analytics |
| `08-admin-catalog.jpeg` | Admin catalog |
| `09-admin-new-track.jpeg` | New track form |
| `10-admin-upload.jpeg` | Audio upload |
| `11-listener-view.jpeg` | Listener RBAC view |

## 8. Running the project

### Quick start (H2)

```powershell
cd frontend
npm install
npm run build

cd ..\backend
$env:PORT = "8081"
$env:JWT_SECRET = "dev-only-secret-change-me-0123456789abcdef0123456789abcdef"
$env:AUTO_ADVANCE = "false"
.\mvnw.cmd spring-boot:run
```

Open <http://localhost:8081>.

### Demo credentials

| Role | Email | Password |
| :--- | :--- | :--- |
| Admin | `admin@aidj.local` | `Admin123!` |
| Host | `host@aidj.local` | `Password123!` |
| Co-DJ | `codj@aidj.local` | `Password123!` |
| Listener | `listener1@aidj.local` … `listener5@aidj.local` | `Password123!` |

Seed lounge `lg_demo`, invite `SP-DEMO`, hosted by DJ Vega.

### PostgreSQL

```powershell
docker compose up -d
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=postgres"
```

### Tests

```powershell
cd backend
.\mvnw.cmd test
```

## 9. Documentation map

| Document | Purpose |
| :--- | :--- |
| [API.md](API.md) | REST endpoints, errors, WebSocket protocol |
| [SCHEMA.md](SCHEMA.md) | ER diagram, tables, indexes, seed data |
| [TESTING.md](TESTING.md) | Test strategy, coverage matrix, metrics |
| [PERFORMANCE.md](PERFORMANCE.md) | Benchmark methodology, results, limitations |
| [DEMO_SCRIPT.md](DEMO_SCRIPT.md) | Ten-minute guided walkthrough |
| [RETROSPECTIVE.md](RETROSPECTIVE.md) | Deviations, lessons, risks, next steps |

## 10. Constraints and non-goals

- No licensed recordings; all audio is synthetic or user-supplied royalty-free.
- Single-process room ownership; horizontal scaling is future work.
- Local benchmarks, not production capacity claims.
- Demo credentials and seeding are for evaluation only.
- Email verification, password reset, MFA, and rate limiting are out of scope for this track.
