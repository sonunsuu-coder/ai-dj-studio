# API Reference

Base URL: `http://localhost:8081/api/v1`

All endpoints except `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`,
and `POST /auth/logout` require:

```http
Authorization: Bearer <accessToken>
Content-Type: application/json
```

The service is reactive; responses are JSON unless noted. Timestamps are epoch milliseconds unless
the field name says otherwise. Track timeline offsets are seconds.

## Authentication

### `POST /auth/register` → `201`

```json
{
  "email": "new.listener@example.com",
  "displayName": "New Listener",
  "password": "at-least-8-chars"
}
```

Returns a token pair. New accounts receive the `LISTENER` role.

### `POST /auth/login` → `200`

```json
{ "email": "host@aidj.local", "password": "Password123!" }
```

### `POST /auth/refresh` → `200`

```json
{ "refreshToken": "<refreshToken>" }
```

### `POST /auth/logout` → `204`

```json
{ "refreshToken": "<refreshToken>" }
```

Revokes the refresh token.

### `GET /auth/me` → `200`

Returns the current user.

**Token response**

```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "b7f2...",
  "tokenType": "Bearer",
  "expiresInSeconds": 1800,
  "user": {
    "id": "u_host",
    "email": "host@aidj.local",
    "displayName": "DJ Vega",
    "role": "HOST",
    "createdAt": 1733700000000
  }
}
```

## Lounges

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/lounges` | authenticated | Create a lounge and become Host |
| `POST` | `/lounges/join` | authenticated | Join by invite code |
| `GET` | `/lounges/invites/{inviteCode}` | authenticated | Public summary for an invite code |
| `GET` | `/lounges/{loungeId}` | member or admin | Full `LoungeState` snapshot |
| `POST` | `/lounges/{loungeId}/start` | Host, Co-DJ, Admin | Start playback |
| `POST` | `/lounges/{loungeId}/end` | Host or Admin | End the session |
| `PATCH` | `/lounges/{loungeId}/lock` | Host or Admin | Lock/unlock listener queue additions |
| `PATCH` | `/lounges/{loungeId}/roles` | Host or Admin | Promote/demote a member (`CO_DJ`/`LISTENER`) |
| `POST` | `/lounges/{loungeId}/transfer-host` | Host or Admin | Transfer host ownership |
| `PATCH` | `/lounges/{loungeId}/moderation/mute` | Host, Co-DJ, Admin | Mute/unmute a member |
| `POST` | `/lounges/{loungeId}/moderation/remove` | Host or Admin | Remove a member |

**Create lounge**

```json
{
  "seedTrackId": "t_neon",
  "vibeProfile": "neon rooftop afterglow",
  "maxParticipants": 50,
  "bpmTolerancePct": 8.0,
  "soundclashEnabled": true,
  "aiVerbosity": "normal"
}
```

`bpmTolerancePct` is clamped to the product rule at 8% for segue decisions. `aiVerbosity` is
`quiet`, `normal`, or `chatty`.

**Join lounge**

```json
{ "inviteCode": "SP-DEMO" }
```

**Lock**

```json
{ "locked": true }
```

**Role change**

```json
{ "userId": "u_l1", "role": "CO_DJ" }
```

**Transfer host**

```json
{ "userId": "u_codj" }
```

**Mute / remove**

```json
{ "userId": "u_l1", "muted": true }
```

```json
{ "userId": "u_l1" }
```

### `LoungeState`

Most mutations return this shape. `canControl` is computed for the requesting user (Host, Co-DJ,
or Admin) and drives UI gating, but the server re-checks every action.

```json
{
  "lounge": {
    "id": "lg_demo",
    "hostUserId": "u_host",
    "hostDisplayName": "DJ Vega",
    "inviteCode": "SP-DEMO",
    "vibeProfile": "neon rooftop afterglow",
    "status": "LIVE",
    "currentTrackId": "t_neon",
    "currentTrackTitle": "Neon Skyline",
    "maxParticipants": 50,
    "participantCount": 4,
    "createdAt": 1733700000000,
    "endedAt": null,
    "soundclashEnabled": true,
    "bpmTolerancePct": 8.0,
    "aiVerbosity": "normal",
    "locked": false,
    "autoDj": true,
    "hostDisconnected": false
  },
  "nowPlaying": {
    "trackId": "t_concrete",
    "title": "Concrete Bloom",
    "artist": "Static Garden",
    "audioAssetUrl": "/media/tracks/t_concrete.wav",
    "bpm": 128.0,
    "camelotKey": "8A",
    "energy": 0.81,
    "valence": 0.55,
    "durationSeconds": 48,
    "startedAt": 1733700100000,
    "currentTs": 12.4,
    "progressPct": 25.8
  },
  "queue": [
    {
      "trackId": "t_voltage",
      "title": "Voltage Bloom",
      "artist": "Grid Runner",
      "bpm": 126.0,
      "camelotKey": "7A",
      "energy": 0.88,
      "position": 1000,
      "voteCount": 2,
      "addedByUserId": "u_l1",
      "addedByName": "Mina"
    }
  ],
  "soundclash": null,
  "pendingCandidates": [],
  "participants": [
    {
      "userId": "u_host",
      "displayName": "DJ Vega",
      "role": "HOST",
      "connected": true,
      "muted": false,
      "latencyMs": 31
    }
  ],
  "sentiment": {
    "score": 0.42,
    "bucket": "positive",
    "sampleSize": 7,
    "windowSeconds": 60,
    "positiveShare": 0.71,
    "negativeShare": 0.0
  },
  "version": 42,
  "serverTime": 1733700124000,
  "canControl": true
}
```

## Queue and playback

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/lounges/{loungeId}/queue` | member | Queue + now playing + version |
| `POST` | `/lounges/{loungeId}/queue` | member | Add a track |
| `POST` | `/lounges/{loungeId}/queue/{trackId}/vote` | member | Upvote (one per member) |
| `POST` | `/lounges/{loungeId}/queue/{trackId}/promote` | Host, Co-DJ, Admin | Move to front |
| `DELETE` | `/lounges/{loungeId}/queue/{trackId}` | Host, Co-DJ, Admin | Remove from queue |
| `POST` | `/lounges/{loungeId}/playback/advance` | Host, Co-DJ, Admin | Advance now playing via AI segue |

**Add track**

```json
{ "trackId": "t_voltage" }
```

Errors: `already_playing`, `already_queued`, `queue_full` (max 50), `lounge_locked`,
`not_a_member`.

## AI DJ

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/lounges/{loungeId}/ai/segue` | member | Rank candidates against the current track |
| `POST` | `/lounges/{loungeId}/ai/ask` | member | Grounded Q&A over track metadata |

**Segue**

```json
{
  "currentTrackId": "t_neon",
  "currentTs": 40.0,
  "candidateTrackIds": ["t_concrete", "t_glass", "t_paper"],
  "currentSentimentScore": 0.35
}
```

```json
{
  "selectedTrackId": "t_concrete",
  "matchReason": {
    "bpmDeltaPct": 3.23,
    "camelotRelation": "same",
    "tempoRelation": "direct",
    "energyFit": 0.97,
    "harmonicScore": 1.0,
    "recencyScore": 1.0,
    "totalScore": 0.991,
    "targetEnergy": 0.8675
  },
  "transitionScript": "No brakes — Concrete Bloom sits in the same 8A pocket at 128.0 BPM (3.23% tempo shift). …",
  "sourceEvents": ["tte_concrete_sample"],
  "generatedAt": "2026-12-09T00:00:00Z"
}
```

Hard filters run before scoring: a candidate with a Camelot clash or incompatible tempo is never
selected. Ranking weights are 50% harmonic closeness, 30% energy fit against
`current.energy + 0.25 × sentiment`, and 20% recency.

**Ask**

```json
{
  "question": "What sample does Neon Skyline use?",
  "trackId": "t_neon"
}
```

```json
{
  "answer": "According to the indexed metadata for \"Neon Skyline\" by Aurora Circuit: …",
  "grounded": true,
  "citations": [
    {
      "id": "tte_neon_sample",
      "ts": 18,
      "type": "sample_credit",
      "text": "The vocal chop is a cleared recreation of a 1979 library-record motif.",
      "sourceRef": "liner-notes/neon-skyline"
    }
  ],
  "trackId": "t_neon",
  "generatedAt": "2026-12-09T00:00:00Z"
}
```

If no indexed entry matches, `grounded` is `false`, `citations` is empty, and the answer explicitly
declines rather than inventing facts.

## Soundclash

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/lounges/{loungeId}/soundclash` | member | Current/next battle |
| `POST` | `/lounges/{loungeId}/soundclash/candidates` | member | Submit a candidate track |
| `POST` | `/lounges/{loungeId}/soundclash/open` | Host, Co-DJ, Admin | Open voting |
| `POST` | `/lounges/{loungeId}/soundclash/vote` | member | Vote for a candidate |
| `POST` | `/lounges/{loungeId}/soundclash/resolve` | Host, Co-DJ, Admin | Resolve and enqueue the winner |

**Submit candidate**

```json
{ "trackId": "t_glass" }
```

**Open**

```json
{
  "durationSeconds": 60,
  "candidateTrackIds": ["t_glass", "t_orbit", "t_chrome"]
}
```

**Vote**

```json
{ "candidateTrackId": "t_glass" }
```

**Resolve** — omit `winningTrackId` to use the current vote leader.

```json
{ "winningTrackId": "t_glass" }
```

## Tracks and metadata

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/tracks` | authenticated | Catalog |
| `GET` | `/tracks/{trackId}` | authenticated | Detail + timeline |
| `GET` | `/tracks/{trackId}/acoustic` | authenticated | BPM/key/energy/valence |
| `GET` | `/tracks/{trackId}/timeline` | authenticated | Authored citation events |

**Track detail**

```json
{
  "id": "t_neon",
  "title": "Neon Skyline",
  "artist": "Aurora Circuit",
  "durationSeconds": 48,
  "audioAssetUrl": "/media/tracks/t_neon.wav",
  "genre": "Synthwave",
  "acoustic": { "bpm": 124.0, "camelotKey": "8A", "energy": 0.78, "valence": 0.72 },
  "timeline": [
    { "id": "tte_neon_sample", "ts": 18, "type": "sample_credit", "text": "…", "sourceRef": "liner-notes/neon-skyline" }
  ],
  "createdAt": 1733700000000
}
```

## Admin catalog

All routes require `ADMIN`; a non-admin receives `403 forbidden`.

| Method | Path | Description |
| :--- | :--- | :--- |
| `POST` | `/admin/tracks` | Create track (optional timeline array) |
| `PUT` | `/admin/tracks/{trackId}` | Replace metadata |
| `DELETE` | `/admin/tracks/{trackId}` | Delete track |
| `POST` | `/admin/tracks/{trackId}/audio` | Multipart upload (`file`) |

**Create/update body**

```json
{
  "title": "Midnight Relay",
  "artist": "Vector Bloom",
  "durationSeconds": 210,
  "audioAssetUrl": null,
  "bpm": 122,
  "camelotKey": "9A",
  "energy": 0.66,
  "valence": 0.48,
  "genre": "Deep House",
  "timeline": [
    { "ts": 0, "type": "artist_bio", "text": "Fictional duo from the demo catalog.", "sourceRef": "catalog/bio" }
  ]
}
```

Camelot keys must match `^(1[0-2]|[1-9])[AB]$`; BPM must be 20–300; energy/valence 0–1.
Uploads accept WAV/MP3/OGG and return `{ "audioAssetUrl": "/media/tracks/..." }`.

## Analytics and recommendations

| Method | Path | Access | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/lounges/{loungeId}/analytics` | Host, Co-DJ, Admin | Session counters + sentiment timeline |
| `GET` | `/me/dashboard` | authenticated | Active/hosted rooms, history, taste |
| `GET` | `/me/recommendations?limit=10` | authenticated | Hybrid recommendations |
| `GET` | `/me/taste` | authenticated | Weighted taste profile |
| `GET` | `/me/history` | authenticated | Lounge history |

`SessionAnalytics` includes `peakParticipants`, `battlesCount`, `aiQuestionsAsked`, `chatMessages`,
`votes`, `segues`, `queueAdds`, `averageSentiment`, and `sentimentTimeline`.

## Error model

Errors use a consistent envelope:

```json
{
  "error": {
    "code": "forbidden",
    "message": "Only the Host or a Co-DJ can perform this action"
  }
}
```

Validation failures include field details:

```json
{
  "error": {
    "code": "validation_failed",
    "message": "camelotKey: Camelot key must be 1A-12A or 1B-12B",
    "details": [
      { "field": "camelotKey", "message": "Camelot key must be 1A-12A or 1B-12B" }
    ]
  }
}
```

| Status | Typical codes |
| :--- | :--- |
| `400` | `validation_failed`, `invalid_request`, `invalid_role` |
| `401` | `unauthorized` (missing/expired token) |
| `403` | `forbidden` (role/membership/lock) |
| `404` | `not_found`, `lounge_not_found`, `track_not_found` |
| `409` | `already_queued`, `queue_full`, `lounge_locked`, `battle_in_progress` |
| `500` | `internal_error` |

## WebSocket protocol

Connect:

```text
ws://localhost:8081/ws/lounges/{loungeId}?token={accessToken}
```

The token is validated during the handshake; membership is re-checked before any state is sent.
The connection closes with policy violation `unauthorized`, `forbidden`, or `lounge_locked` when
appropriate. The client sends JSON frames and receives frames in this shape:

```json
{ "event": "lounge.state", "data": { "...": "..." }, "serverTime": 1733700124000 }
```

### Client → server

| `type` | Payload | Access |
| :--- | :--- | :--- |
| `ping` | `{ "clientTs": 1733700124000 }` | connected |
| `latency.report` | `{ "latencyMs": 31 }` | connected |
| `chat.send` | `{ "body": "this drop is huge" }` | member, not muted |
| `chat.typing` | `{ "typing": true }` | member |
| `chat.react` | `{ "messageId": "...", "emoji": "🔥" }` | member |
| `queue.add` | `{ "trackId": "t_glass" }` | member, unlocked |
| `queue.vote` | `{ "trackId": "t_glass" }` | member |
| `queue.promote` | `{ "trackId": "t_glass" }` | control |
| `queue.remove` | `{ "trackId": "t_glass" }` | control |
| `playback.advance` | `{}` | control |
| `soundclash.submit` | `{ "trackId": "t_glass" }` | member |
| `soundclash.open` | `{ "durationSeconds": 60, "candidateTrackIds": ["t_glass"] }` | control |
| `soundclash.vote` | `{ "candidateTrackId": "t_glass" }` | member |
| `soundclash.resolve` | `{ "winningTrackId": "t_glass" }` | control |
| `ai.ask` | `{ "question": "Who produced this?", "trackId": "t_neon" }` | member |

Clients may send either `{ "type": "...", "payload": { ... } }` (SPA format) or a flat
`{ "type": "...", ... }` frame. Failures return `{ "event": "error", "data": { "code", "message" } }`
without closing the socket, so a rejected action cannot take down the session.

### Server → client

| `event` | Meaning |
| :--- | :--- |
| `lounge.connected` | Handshake accepted; identity + connection ID |
| `lounge.state` | Full `LoungeState` snapshot on connect |
| `lounge.chat.history` | Last 60 messages |
| `lounge.chat.message` | New chat/AI message |
| `lounge.chat.typing` | Typing indicator |
| `lounge.chat.reaction` | Reaction added |
| `lounge.sentiment.score` | Updated rolling sentiment |
| `lounge.queue.update` | Queue changed (add/vote/promote/remove/advance) |
| `lounge.playback.started` | Playback started |
| `lounge.ai.segue` | Selected segue + script |
| `lounge.ai.answer` | Grounded Q&A answer |
| `lounge.ai.dj_announcement` | AI transition chatter |
| `lounge.soundclash.pending` | Candidate submitted |
| `lounge.soundclash.open` | Voting opened |
| `lounge.soundclash.vote` | Vote tally changed |
| `lounge.soundclash.resolved` | Winner decided and queued |
| `lounge.presence.update` | Participant connected/disconnected |
| `lounge.host.disconnected` / `lounge.host.reconnected` | Host presence transitions |
| `lounge.host.transferred` | Failover or explicit transfer |
| `lounge.roles.update` | Role changed |
| `lounge.settings.update` | Lock changed |
| `lounge.moderation.update` | Mute/remove |
| `lounge.ended` | Session ended |
| `pong` | Heartbeat reply (`clientTs`, `serverTime`) |
| `ping` | Server heartbeat every 25 s |
| `error` | Rejected frame (`code`, `message`) |

## Rate/queue limits

- Maximum queue length: **50** tracks.
- One vote per member per queue entry; re-voting is idempotent.
- Chat body limit: 500 characters (sanitized).
- Soundclash: 2–4 candidates per battle; one vote per member per battle.
- Track additions are rejected for the currently playing track and duplicates.
