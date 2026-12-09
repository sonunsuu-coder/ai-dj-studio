import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';
import Topbar from '../components/Topbar';
import { Empty, Field, Spinner, Toast, fmt, statusClass, timeAgo } from '../lib/ui';

function LoungeCard({ lounge, onOpen }) {
  return (
    <button className="lounge-card" onClick={() => onOpen(lounge.id)} type="button">
      <div className="lounge-card-top">
        <span className={`status-pill ${statusClass(lounge.status)}`}>{lounge.status}</span>
        <span className="muted">
          {lounge.participantCount}/{lounge.maxParticipants} in the room
        </span>
      </div>
      <div className="lounge-vibe">{lounge.vibeProfile}</div>
      <div className="lounge-meta">
        {lounge.currentTrackTitle || 'Waiting for the first track'} · hosted by {lounge.hostDisplayName}
      </div>
      <div className="lounge-foot">
        <span className="invite">#{lounge.inviteCode}</span>
        <span>{timeAgo(lounge.createdAt)}</span>
      </div>
    </button>
  );
}

export default function Dashboard() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [data, setData] = useState(null);
  const [recs, setRecs] = useState([]);
  const [taste, setTaste] = useState(null);
  const [tracks, setTracks] = useState([]);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);
  const [busy, setBusy] = useState('');
  const [joinCode, setJoinCode] = useState('SP-DEMO');
  const [form, setForm] = useState({
    seedTrackId: '',
    vibeProfile: 'Neon rooftop / melodic house',
    maxParticipants: 50,
    bpmTolerancePct: 8,
    soundclashEnabled: true,
    aiVerbosity: 'normal'
  });

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [dashboard, recommendations, tasteProfile, catalog] = await Promise.all([
          api.dashboard(),
          api.recommendations(6),
          api.taste(),
          api.tracks()
        ]);
        if (cancelled) return;
        setData(dashboard);
        setRecs(recommendations);
        setTaste(tasteProfile);
        setTracks(catalog);
        setForm((current) => ({ ...current, seedTrackId: current.seedTrackId || catalog[0]?.id || '' }));
      } catch (err) {
        if (!cancelled) setError(err.message || 'Could not load your dashboard');
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  const join = async (code) => {
    if (!code.trim()) return;
    setBusy('join');
    try {
      const state = await api.join(code.trim().toUpperCase());
      navigate(`/lounges/${state.lounge.id}`);
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const create = async (event) => {
    event.preventDefault();
    setBusy('create');
    try {
      const created = await api.createLounge({
        ...form,
        maxParticipants: Number(form.maxParticipants),
        bpmTolerancePct: Number(form.bpmTolerancePct)
      });
      navigate(`/lounges/${created.loungeId}`);
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  if (error) {
    return (
      <div className="screen">
        <Topbar />
        <div className="container">
          <Empty title="Dashboard unavailable" hint={error} />
        </div>
      </div>
    );
  }

  if (!data) {
    return (
      <div className="screen">
        <Topbar />
        <div className="container">
          <Spinner label="Warming up your dashboard…" />
        </div>
      </div>
    );
  }

  const active = data.activeLounges || [];
  const hosted = data.hostedLounges || [];
  const history = data.history || [];
  const stats = [
    { label: 'Active rooms', value: active.length },
    { label: 'Hosting', value: hosted.length },
    { label: 'Tracks played', value: taste?.tracksPlayed ?? 0 },
    { label: 'Recommendations', value: recs.length }
  ];

  return (
    <div className="screen">
      <Topbar />
      <main className="container dashboard">
        <section className="dash-hero">
          <div>
            <div className="eyebrow">Welcome back, {user?.displayName}</div>
            <h1>
              Pick the room.
              <br />
              <span className="gradient-text">Let the crowd shape the set.</span>
            </h1>
            <p className="muted hero-sub">
              Start a lounge, drop the invite code in chat, and let the queue, sentiment meter,
              and AI DJ keep the floor moving.
            </p>
          </div>
          <div className="stat-row">
            {stats.map((stat) => (
              <div className="stat" key={stat.label}>
                <span className="stat-value">{stat.value}</span>
                <span className="stat-label">{stat.label}</span>
              </div>
            ))}
          </div>
        </section>

        <div className="dash-grid">
          <section className="dash-main">
            <div className="section-head">
              <h2>Your rooms</h2>
              <span className="muted small">Live now and recently active</span>
            </div>
            {active.length || hosted.length ? (
              <div className="lounge-list">
                {[...active, ...hosted.filter((room) => !active.some((item) => item.id === room.id))].map(
                  (lounge) => (
                    <LoungeCard key={lounge.id} lounge={lounge} onOpen={(id) => navigate(`/lounges/${id}`)} />
                  )
                )}
              </div>
            ) : (
              <Empty
                title="No rooms yet"
                hint="Create a lounge or join the seeded demo room with invite code SP-DEMO."
              />
            )}

            <div className="section-head">
              <h2>For your taste</h2>
              <span className="muted small">Hybrid content + collaborative picks</span>
            </div>
            <div className="rec-grid">
              {recs.map((rec) => (
                <article className="rec-card" key={rec.track.id}>
                  <div className="rec-top">
                    <span className="chip key">{rec.track.acoustic?.camelotKey}</span>
                    <span className="rec-score">{fmt(rec.score * 100)}%</span>
                  </div>
                  <h3>{rec.track.title}</h3>
                  <div className="muted">{rec.track.artist}</div>
                  <div className="rec-meta">
                    {fmt(rec.track.acoustic?.bpm)} BPM · energy {fmt(rec.track.acoustic?.energy * 100)}%
                  </div>
                  <p className="rec-reason">{rec.reason}</p>
                </article>
              ))}
              {!recs.length && <Empty title="No recommendations yet" hint="Play a few tracks first." />}
            </div>

            <div className="section-head">
              <h2>Room history</h2>
            </div>
            {history.length ? (
              <div className="history-list">
                {history.slice(0, 6).map((item, index) => (
                  <div className="history-row" key={`${item.loungeId}-${index}`}>
                    <div>
                      <strong>{item.vibeProfile}</strong>
                      <div className="muted small">
                        {item.role} · joined {timeAgo(item.joinedAt)}
                      </div>
                    </div>
                    <span className={`status-pill ${statusClass(item.status)}`}>{item.status}</span>
                  </div>
                ))}
              </div>
            ) : (
              <Empty title="No history yet" hint="Join a room to start building your taste profile." />
            )}
          </section>

          <aside className="dash-side">
            <div className="card create-card">
              <div className="card-head">
                <h3>Start a lounge</h3>
                <span className="muted small">You host</span>
              </div>
              <form className="stack" onSubmit={create}>
                <Field label="Seed track">
                  <select
                    className="input"
                    value={form.seedTrackId}
                    onChange={(event) => setForm({ ...form, seedTrackId: event.target.value })}
                    required
                  >
                    {tracks.map((track) => (
                      <option key={track.id} value={track.id}>
                        {track.title} · {fmt(track.acoustic?.bpm)} BPM · {track.acoustic?.camelotKey}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="Vibe">
                  <input
                    className="input"
                    value={form.vibeProfile}
                    onChange={(event) => setForm({ ...form, vibeProfile: event.target.value })}
                    maxLength={80}
                    required
                  />
                </Field>
                <div className="form-row">
                  <Field label="Max listeners">
                    <input
                      className="input"
                      type="number"
                      min={2}
                      max={200}
                      value={form.maxParticipants}
                      onChange={(event) => setForm({ ...form, maxParticipants: event.target.value })}
                    />
                  </Field>
                  <Field label="BPM tolerance %">
                    <input
                      className="input"
                      type="number"
                      min={0}
                      max={25}
                      step={0.5}
                      value={form.bpmTolerancePct}
                      onChange={(event) => setForm({ ...form, bpmTolerancePct: event.target.value })}
                    />
                  </Field>
                </div>
                <div className="form-row">
                  <Field label="AI verbosity">
                    <select
                      className="input"
                      value={form.aiVerbosity}
                      onChange={(event) => setForm({ ...form, aiVerbosity: event.target.value })}
                    >
                      <option value="quiet">Quiet</option>
                      <option value="normal">Normal</option>
                      <option value="chatty">Chatty</option>
                    </select>
                  </Field>
                  <label className="check-field">
                    <input
                      type="checkbox"
                      checked={form.soundclashEnabled}
                      onChange={(event) => setForm({ ...form, soundclashEnabled: event.target.checked })}
                    />
                    <span>Soundclash</span>
                  </label>
                </div>
                <button className="btn primary wide" disabled={busy === 'create'} type="submit">
                  {busy === 'create' ? 'Creating…' : 'Create room'}
                </button>
              </form>
            </div>

            <div className="card join-card">
              <div className="card-head">
                <h3>Join with invite</h3>
              </div>
              <div className="join-row">
                <input
                  className="input invite-input"
                  value={joinCode}
                  onChange={(event) => setJoinCode(event.target.value.toUpperCase())}
                  placeholder="SP-DEMO"
                  maxLength={16}
                />
                <button
                  className="btn primary"
                  onClick={() => join(joinCode)}
                  disabled={busy === 'join'}
                  type="button"
                >
                  Join
                </button>
              </div>
              <button className="btn ghost wide" onClick={() => join('SP-DEMO')} disabled={busy === 'join'} type="button">
                Enter the seeded demo room
              </button>
              <p className="hint">
                Demo lounge <code>lg_demo</code> · invite <code>SP-DEMO</code> · hosted by DJ Vega.
              </p>
            </div>

            {taste && (
              <div className="card taste-card">
                <div className="card-head">
                  <h3>Your taste profile</h3>
                  <span className="muted small">{taste.tracksPlayed} plays</span>
                </div>
                <div className="taste-grid">
                  <div>
                    <span className="stat-value">{fmt(taste.averageBpm)}</span>
                    <span className="stat-label">avg BPM</span>
                  </div>
                  <div>
                    <span className="stat-value">{fmt(taste.averageEnergy * 100)}%</span>
                    <span className="stat-label">energy</span>
                  </div>
                  <div>
                    <span className="stat-value">{fmt(taste.averageValence * 100)}%</span>
                    <span className="stat-label">valence</span>
                  </div>
                </div>
                <div className="chip-row">
                  {(taste.preferredKeys || []).map((key) => (
                    <span className="chip key" key={key}>
                      {key}
                    </span>
                  ))}
                  {(taste.topGenres || []).map((genre) => (
                    <span className="chip" key={genre}>
                      {genre}
                    </span>
                  ))}
                </div>
              </div>
            )}
          </aside>
        </div>
      </main>
      {toast && <Toast message={toast.message} tone={toast.tone} onClose={() => setToast(null)} />}
    </div>
  );
}
