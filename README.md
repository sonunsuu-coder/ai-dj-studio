# AI DJ Studio

A full-stack, collaborative live-DJ platform where a crowd curates the queue in real time and a
sentiment-aware AI DJ chooses harmonically safe transitions. Built for Track A as a reactive
Java/Spring Boot backend plus a dark, responsive React single-page app.

![Live lounge](docs/evidence/03-lounge-console.jpeg)

## Highlights

- **Four-role RBAC** (`LISTENER`, `CO_DJ`, `HOST`, `ADMIN`) enforced on both REST and WebSocket
  transports by the same service layer.
- **Hard segue constraints**: BPM within ±8% (or clean half/double-time) and Camelot key
  identical, relative, or adjacent — no clashes, ever.
- **Sentiment-aware energy curve** driven by rolling chat sentiment and emoji reactions.
- **Grounded AI DJ**: every answer and transition script cites authored track metadata; unknown
  questions are declined instead of hallucinated.
- **Soundclash battles** with live crowd voting and automatic winner promotion into the queue.
- **Synthetic audio**: deterministic 22,050 Hz WAVs are generated at startup, so the demo needs no
  licensed music.
- **Zero-setup persistence**: file-backed H2 in PostgreSQL mode by default, with a PostgreSQL 16
  profile and Docker Compose for the spec-compliant path.
- **Measured acceptance criteria**: 30 automated tests, sentiment accuracy 100% (75/75),
  Precision@5 0.80, queue sync P95 ≈ 13 ms, AI segue P95 ≈ 60 ms.

## Architecture

```mermaid
flowchart LR
  Browser[React SPA<br/>HashRouter] -->|REST /api/v1| API[Spring WebFlux]
  Browser <-->|WebSocket /ws/lounges/{id}| WS[LoungeWebSocketHandler]
  API --> Services[Domain services]
  WS --> Services
  Services --> Room[(In-memory RoomState<br/>authoritative session)]
  Services --> Buffer[Batched persistence]
  Buffer --> DB[(H2 file / PostgreSQL 16)]
  Services --> Media[Synthetic WAV generator<br/>/media/**]
  Services --> AI[Grounded RAG + segue engine]
```

| Layer | Choice |
| :--- | :--- |
| Runtime | Java 21 target (verified on JDK 25), Spring Boot 3.5.16 |
| Web | Spring WebFlux / Netty, WebSocket |
| Persistence | Spring Data R2DBC; H2 (PostgreSQL mode) or PostgreSQL 16 |
| Security | Stateless JWT access + refresh tokens, BCrypt, reactive RBAC |
| Frontend | React 18, Vite 6, HashRouter, custom CSS |
| Tests | JUnit 5, Reactor Test, Spring Boot Test, `spring-security-test` |

## Quick start (H2, no Docker)

Prerequisites: JDK 21+ and Node.js 18+.

```powershell
cd C:\Users\JS\ai-dj-studio\frontend
npm install
npm run build

cd ..\backend
$env:PORT = "8081"
$env:JWT_SECRET = "dev-only-secret-change-me-0123456789abcdef0123456789abcdef"
$env:AUTO_ADVANCE = "false"
.\mvnw.cmd spring-boot:run
```

Open <http://localhost:8081>. The SPA is served directly by Spring Boot from
`frontend/dist` (and from the classpath when packaged). Vite's dev proxy also expects the backend
on port 8081; keep `PORT=8081` if you use `npm run dev`.

> `JWT_SECRET` is read from the environment only. If it is absent the app generates an ephemeral
> key and logs a warning, which invalidates tokens on restart.

### Demo accounts

| Role | Email | Password |
| :--- | :--- | :--- |
| Admin | `admin@aidj.local` | `Admin123!` |
| Host | `host@aidj.local` | `Password123!` |
| Co-DJ | `codj@aidj.local` | `Password123!` |
| Listener | `listener1@aidj.local` … `listener5@aidj.local` | `Password123!` |

Seed lounge: **`lg_demo`**, invite code **`SP-DEMO`**, hosted by DJ Vega (`u_host`). Eight
fictional tracks and synthetic interactions are seeded on first start.

### PostgreSQL profile

```powershell
docker compose up -d
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=postgres"
```

The container exposes PostgreSQL on host port **5433** (database/user `aidj`). Override with
`DB_URL`, `DB_USER`, `DB_PASSWORD`, or `POSTGRES_PASSWORD`.

## Tests

```powershell
cd backend
.\mvnw.cmd test
```

The suite runs against an isolated in-memory H2 database and disables auto-advance to stay
deterministic. Latest results:

| Test class | Tests | What it proves |
| :--- | ---: | :--- |
| `SentimentServiceTest` | 5 | 100% accuracy on a 75-example labeled set, negation/intensifier/emoji behavior |
| `RecommendationEngineTest` | 4 | Precision@5 = 0.80, ranking, taste profile, cold start |
| `AcousticMatcherTest` | 11 | Hard segue rules, ±8% boundary, Camelot wrap, ranking |
| `QueueStateMachineTest` | 8 | Queue invariants, voting, lock/RBAC, concurrent votes |
| `RbacAndRealtimeIntegrationTest` | 1 | REST + WebSocket RBAC, queue lock, broadcast latency budgets |
| `AiDjStudioApplicationTests` | 1 | Full application context loads |
| **Total** | **30** | **0 failures** |

See [docs/TESTING.md](docs/TESTING.md) and [docs/PERFORMANCE.md](docs/PERFORMANCE.md) for the full
methodology.

## Configuration

All secrets come from the environment; nothing sensitive is committed.

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `PORT` | `8080` | HTTP port (use `8081` for the bundled Vite proxy) |
| `JWT_SECRET` | ephemeral | HMAC signing secret, 32+ chars |
| `JWT_ACCESS_MINUTES` | `30` | Access-token lifetime |
| `JWT_REFRESH_DAYS` | `7` | Refresh-token lifetime |
| `DB_URL` | H2 file | R2DBC connection URL |
| `DB_USER` / `DB_PASSWORD` | `sa` / empty | Database credentials |
| `SEED_ENABLED` | `true` | Seed demo users/tracks/lounge |
| `MEDIA_DIR` | `./uploads` | Generated and uploaded audio |
| `AUTO_ADVANCE` | `true` | Automatic playback advance |
| `OUTRO_WINDOW_SECONDS` | `12` | Auto-advance trigger window |
| `PLAYBACK_TICK_MILLIS` | `1000` | Scheduler tick |
| `CORS_ORIGINS` | `http://localhost:5173,...` | Allowed browser origins |
| `AI_PROVIDER` | `template` | `template` or an OpenAI-compatible provider |
| `AI_BASE_URL`, `AI_MODEL`, `AI_API_KEY` | empty | Optional LLM settings |
| `WEB_DIST_LOCATION` | `file:../frontend/dist/` | Dev SPA location |

## Documentation

| Document | Contents |
| :--- | :--- |
| [docs/PRD-RETROSPECTIVE.md](docs/PRD-RETROSPECTIVE.md) | Product requirements, features, acceptance results |
| [docs/API.md](docs/API.md) | REST reference, error model, WebSocket protocol |
| [docs/SCHEMA.md](docs/SCHEMA.md) | ER diagram and table-by-table schema |
| [docs/TESTING.md](docs/TESTING.md) | Test strategy, coverage matrix, how to run |
| [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | Latency methodology and measured results |
| [docs/DEMO_SCRIPT.md](docs/DEMO_SCRIPT.md) | Ten-minute guided demo |
| [docs/RETROSPECTIVE.md](docs/RETROSPECTIVE.md) | Deviations, lessons learned, next steps |

## Project layout

```text
ai-dj-studio/
├─ backend/                 Spring Boot service
│  ├─ src/main/java/com/spotify/aidj/
│  │  ├─ config/            security, WebSocket, CORS, static media
│  │  ├─ domain/            13 R2DBC entities
│  │  ├─ repository/        reactive repositories
│  │  ├─ room/              authoritative in-memory session state
│  │  ├─ security/          JWT filter, roles, current-user resolution
│  │  ├─ service/           acoustic/sentiment/RAG/queue/recommendation logic
│  │  ├─ web/               REST controllers
│  │  └─ ws/                WebSocket handler and clients
│  ├─ src/main/resources/   application.yml, schema.sql, postgres profile
│  └─ src/test/             30 automated tests
├─ frontend/                React + Vite SPA
│  ├─ src/pages/            Login, Dashboard, Lounge, Admin
│  ├─ src/components/       shared shell/topbar
│  └─ src/lib/, api.js, ws.js, auth.jsx
├─ docs/                    specs, API, schema, testing, performance, demo
├─ docker-compose.yml       PostgreSQL 16 on port 5433
└─ .gitignore               excludes build output, runtime data, secrets, logs
```

## Security notes

- Server-side authorization is authoritative; hiding a button in the SPA is never the only check.
- WebSocket mutations call the same services as REST, so switching transports cannot bypass RBAC.
- Passwords are BCrypt-hashed; refresh tokens are stored as hashes and revoked on logout.
- The seeded demo credentials and H2 defaults are for local evaluation only. Set a strong
  `JWT_SECRET`, disable seeding (`SEED_ENABLED=false`), and use the PostgreSQL profile for anything
  beyond a demo.

## License / assets

All music metadata, artist names, users, and audio are fictional and generated. No licensed
recordings are included.
