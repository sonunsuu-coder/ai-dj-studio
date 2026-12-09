# Demo Script

A ten-minute walkthrough that hits every acceptance criterion. Use two browser windows (or one
normal + one private window) so Host and Listener can act simultaneously.

## Before you start

```powershell
# terminal 1 — frontend
cd C:\Users\JS\ai-dj-studio\frontend
npm install
npm run build

# terminal 2 — backend
cd C:\Users\JS\ai-dj-studio\backend
$env:PORT = "8081"
$env:JWT_SECRET = "dev-only-secret-change-me-0123456789abcdef0123456789abcdef"
$env:AUTO_ADVANCE = "false"
.\mvnw.cmd spring-boot:run
```

Open <http://localhost:8081> in both windows. `AUTO_ADVANCE=false` keeps the now-playing track
stable while you talk; use **Advance** manually to show a segue.

Optional clean seed: stop the backend, delete `backend/data/aidj.mv.db` and `backend/uploads/`,
then restart. The app recreates users, tracks, timeline facts, `lg_demo`, and synthetic WAVs.

## Cast

| Window | Account | Role |
| :--- | :--- | :--- |
| A | Host one-click (`host@aidj.local`) | Host / DJ Vega |
| B | Listener one-click (`listener1@aidj.local`) | Listener / Mina |
| Optional | Admin one-click (`admin@aidj.local`) | Admin |

Seeded room: **`lg_demo`**, invite **`SP-DEMO`**.

---

## 1. Login and roles (45 s)

1. Window A: click the **Host** demo account. Point out the one-click credentials and the
   "synthetic demo audio" note.
2. Window B: click the **Listener** demo account.
3. On the Host dashboard, show **Active rooms**, **Your taste profile**, and **For your taste**
   recommendations. Explain that recommendations are hybrid content + collaborative filtering.

Evidence: `docs/evidence/01-login.jpeg`, `docs/evidence/02-host-dashboard.jpeg`.

## 2. Enter the seeded lounge (30 s)

1. Window A: open `lg_demo` from **Your rooms** (or join with `SP-DEMO`).
2. Point out the live header: vibe profile, participant count, role, connection status.
3. Window B: join the same room with invite code `SP-DEMO`.

Evidence: `docs/evidence/03-lounge-console.jpeg`.

## 3. Playback and queue (90 s)

1. Window A: press **Play** to start the generated WAV. The progress bar advances.
2. Window A: in the queue, add a track (for example `Concrete Bloom`, 128 BPM / 8A).
3. Window B: vote for that queue item. The count and order update without a refresh.
4. Window A: press **Advance**. Call out the AI segue card:
   - selected track,
   - BPM delta and tempo relation,
   - Camelot relation (same/relative/adjacent),
   - energy fit and the transition script with a citation.
5. Mention that `t_paper` (118 BPM / 10A) is deliberately incompatible with the 8A pocket and will
   never be selected by the matcher.

Evidence: `docs/evidence/05-lounge-live.jpeg`.

## 4. Grounded AI Q&A (60 s)

1. Window A: in **AI DJ**, ask: `What sample does Neon Skyline use?`
2. Show the answer plus the citation card. The answer is assembled only from the indexed
   `sample_credit` timeline entry.
3. Ask an unsupported question, for example `Who won the 1998 World Cup?`. The answer declines and
   `grounded` is false — no hallucinated lore.
4. Optional: ask about BPM/key to show the acoustic-profile citation.

Evidence: `docs/evidence/04-grounded-ai-qa.jpeg`.

## 5. Chat and sentiment (45 s)

1. Window B: send `this transition is unreal, the energy is perfect`.
2. Window A: send `not sure about this one`.
3. Point out per-message sentiment labels and the rolling 60-second room meter moving toward
   positive. Explain that sentiment shifts the AI's target energy (`current.energy + 0.25 × score`).
4. Add an emoji reaction to a message.

## 6. Soundclash (90 s)

1. Window A: open the **Soundclash** panel and submit two or more candidates (for example
   `Glass Horizon` and `Chrome Vector`).
2. Press **Open battle**; voting runs for 90 seconds.
3. Window B: vote for a candidate. Window A: vote for the other.
4. Press **Resolve**. The winner is promoted into the queue and the result is broadcast.
5. Call out that the same candidate list is capped at four and the current track cannot compete.

Evidence: `docs/evidence/06-soundclash-live.jpeg`.

## 7. Host controls and RBAC (60 s)

1. Window A: press **Lock queue**.
2. Window B: try to add a track. The server returns a permission error; the UI explains the queue
   is locked.
3. Window A: add a track successfully while locked (host bypass).
4. Window B: confirm there is no **AI segue** or **Advance** control. This is defense in depth:
   the UI hides it, and the server returns `403` if called directly.
5. Optional: Window A promotes the listener to Co-DJ and shows the new capabilities.

Evidence: `docs/evidence/11-listener-view.jpeg`.

## 8. Analytics (30 s)

1. Window A: open **Session analytics**.
2. Show peak participants, chat messages, AI questions, votes, segues, battles, average sentiment,
   and the sentiment timeline.
3. Note that only Host/Co-DJ/Admin can open it; listeners receive `403`.

Evidence: `docs/evidence/07-session-analytics.jpeg`.

## 9. Admin catalog (90 s)

1. Window C (Admin): open the catalog.
2. Show the seeded eight tracks and their BPM/Camelot values.
3. Create a track: title `Midnight Relay`, artist `Vector Bloom`, 122 BPM, `9A`, energy `0.66`,
   valence `0.48`. Save. A deterministic synthetic WAV is generated.
4. Upload an audio file to an existing track to show the multipart path. Use only generated or
   royalty-free audio.
5. Optional: show that the Host account cannot see or call the admin catalog (403).

Evidence: `docs/evidence/08-admin-catalog.jpeg`, `09-admin-new-track.jpeg`,
`10-admin-upload.jpeg`.

## 10. Verification close (45 s)

1. Switch to the terminal and show the latest test output:

   ```powershell
   cd backend
   .\mvnw.cmd test
   ```

2. Read the acceptance results:
   - sentiment accuracy **100% (75/75)**;
   - Precision@5 **0.80**;
   - queue sync median **~7 ms**, P95 **~13 ms**;
   - AI segue P95 **~60 ms**;
   - **30 tests, 0 failures**.
3. Point to `docs/PERFORMANCE.md`, `docs/TESTING.md`, and `docs/SCHEMA.md` for methodology and
   schema details.
4. Close with the limitations: local benchmark, in-memory room authority, template RAG by default,
   and demo credentials that must be replaced for any real deployment.

---

## Fallback plan

| Problem | Recovery |
| :--- | :--- |
| Port 8080 is occupied (Docker Desktop) | Use `PORT=8081` as shown |
| Frontend assets missing | `cd frontend; npm run build` |
| Stale demo data | Stop backend, delete `backend/data/aidj.mv.db`, restart |
| Audio blocked by the browser | Click **Play** again (user-gesture requirement) |
| WebSocket disconnected | The client reconnects with exponential backoff; check the header status |
| JWT tokens invalid after restart | Log in again; the default ephemeral secret rotates |
| Need PostgreSQL | `docker compose up -d`, then run with the `postgres` profile |

## Timing

| Section | Time |
| :--- | ---: |
| Login and dashboard | 0:45 |
| Lounge entry | 0:30 |
| Playback/queue/segue | 1:30 |
| Grounded Q&A | 1:00 |
| Chat/sentiment | 0:45 |
| Soundclash | 1:30 |
| RBAC | 1:00 |
| Analytics | 0:30 |
| Admin | 1:30 |
| Close | 0:45 |
| **Total** | **~10 min** |
