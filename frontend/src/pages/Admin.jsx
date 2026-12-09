import { useEffect, useMemo, useState } from 'react';
import { api } from '../api';
import Topbar from '../components/Topbar';
import { Empty, Field, Modal, Spinner, Toast, fmt } from '../lib/ui';

const CAMELOT_KEYS = Array.from({ length: 12 }, (_, index) => [`${index + 1}A`, `${index + 1}B`]).flat();
const EMPTY_FORM = {
  title: '',
  artist: '',
  durationSeconds: 90,
  bpm: 124,
  camelotKey: '8A',
  energy: 0.6,
  valence: 0.6,
  genre: ''
};

function TrackForm({ initial, onSubmit, onCancel, busy }) {
  const [form, setForm] = useState(() => ({
    ...EMPTY_FORM,
    ...(initial
      ? {
          title: initial.title,
          artist: initial.artist,
          durationSeconds: initial.durationSeconds,
          bpm: initial.acoustic?.bpm,
          camelotKey: initial.acoustic?.camelotKey,
          energy: initial.acoustic?.energy,
          valence: initial.acoustic?.valence,
          genre: initial.genre || ''
        }
      : {})
  }));
  const [error, setError] = useState('');

  const submit = (event) => {
    event.preventDefault();
    const bpm = Number(form.bpm);
    const energy = Number(form.energy);
    const valence = Number(form.valence);
    const durationSeconds = Number(form.durationSeconds);
    if (!(bpm >= 20 && bpm <= 300)) {
      setError('BPM must be between 20 and 300.');
      return;
    }
    if (!(energy >= 0 && energy <= 1) || !(valence >= 0 && valence <= 1)) {
      setError('Energy and valence must be between 0 and 1.');
      return;
    }
    onSubmit({
      title: form.title.trim(),
      artist: form.artist.trim(),
      durationSeconds,
      bpm,
      camelotKey: form.camelotKey,
      energy,
      valence,
      genre: form.genre.trim() || null
    });
  };

  return (
    <form className="stack" onSubmit={submit}>
      <div className="form-row">
        <Field label="Title">
          <input
            className="input"
            value={form.title}
            onChange={(event) => setForm({ ...form, title: event.target.value })}
            maxLength={200}
            required
          />
        </Field>
        <Field label="Artist">
          <input
            className="input"
            value={form.artist}
            onChange={(event) => setForm({ ...form, artist: event.target.value })}
            maxLength={200}
            required
          />
        </Field>
      </div>
      <div className="form-row three">
        <Field label="Duration (s)" hint="1–3600">
          <input
            className="input"
            type="number"
            min={1}
            max={3600}
            value={form.durationSeconds}
            onChange={(event) => setForm({ ...form, durationSeconds: event.target.value })}
            required
          />
        </Field>
        <Field label="BPM" hint="20–300">
          <input
            className="input"
            type="number"
            min={20}
            max={300}
            step={0.1}
            value={form.bpm}
            onChange={(event) => setForm({ ...form, bpm: event.target.value })}
            required
          />
        </Field>
        <Field label="Camelot key">
          <select
            className="input"
            value={form.camelotKey}
            onChange={(event) => setForm({ ...form, camelotKey: event.target.value })}
          >
            {CAMELOT_KEYS.map((key) => (
              <option key={key} value={key}>
                {key}
              </option>
            ))}
          </select>
        </Field>
      </div>
      <div className="form-row three">
        <Field label="Energy" hint="0.0 – 1.0">
          <input
            className="input"
            type="number"
            min={0}
            max={1}
            step={0.01}
            value={form.energy}
            onChange={(event) => setForm({ ...form, energy: event.target.value })}
            required
          />
        </Field>
        <Field label="Valence" hint="0.0 – 1.0">
          <input
            className="input"
            type="number"
            min={0}
            max={1}
            step={0.01}
            value={form.valence}
            onChange={(event) => setForm({ ...form, valence: event.target.value })}
            required
          />
        </Field>
        <Field label="Genre">
          <input
            className="input"
            value={form.genre}
            onChange={(event) => setForm({ ...form, genre: event.target.value })}
            maxLength={80}
            placeholder="Melodic house"
          />
        </Field>
      </div>
      {error && <div className="form-error">{error}</div>}
      <div className="modal-actions">
        <button className="btn ghost" onClick={onCancel} type="button">
          Cancel
        </button>
        <button className="btn primary" disabled={busy} type="submit">
          {busy ? 'Saving…' : initial ? 'Save changes' : 'Create track'}
        </button>
      </div>
    </form>
  );
}

export default function Admin() {
  const [tracks, setTracks] = useState(null);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);
  const [busy, setBusy] = useState('');
  const [modal, setModal] = useState(null);
  const [query, setQuery] = useState('');
  const [uploadTarget, setUploadTarget] = useState(null);
  const [uploadFile, setUploadFile] = useState(null);

  const load = async () => {
    try {
      setTracks(await api.tracks());
      setError('');
    } catch (err) {
      setError(err.message || 'Could not load the catalog');
    }
  };

  useEffect(() => {
    load();
  }, []);

  const filtered = useMemo(() => {
    const needle = query.trim().toLowerCase();
    if (!needle) return tracks || [];
    return (tracks || []).filter((track) =>
      [track.title, track.artist, track.genre, track.acoustic?.camelotKey]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(needle))
    );
  }, [tracks, query]);

  const create = async (body) => {
    setBusy('save');
    try {
      await api.adminCreateTrack(body);
      setModal(null);
      setToast({ message: 'Track created with generated synthetic audio.', tone: 'success' });
      await load();
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const update = async (trackId, body) => {
    setBusy('save');
    try {
      await api.adminUpdateTrack(trackId, body);
      setModal(null);
      setToast({ message: 'Track updated.', tone: 'success' });
      await load();
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const remove = async (track) => {
    if (!window.confirm(`Delete "${track.title}" from the catalog?`)) return;
    setBusy(track.id);
    try {
      await api.adminDeleteTrack(track.id);
      setToast({ message: 'Track deleted.', tone: 'success' });
      await load();
    } catch (err) {
      setToast({ message: err.message, tone: 'error' });
    } finally {
      setBusy('');
    }
  };

  const upload = async (event) => {
    event.preventDefault();
    if (!uploadTarget || !uploadFile) return;
    setBusy('upload');
    try {
      await api.adminUploadAudio(uploadTarget.id, uploadFile);
      setUploadTarget(null);
      setUploadFile(null);
      setToast({ message: 'Audio uploaded.', tone: 'success' });
      await load();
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
          <Empty title="Catalog unavailable" hint={error} />
        </div>
      </div>
    );
  }

  if (!tracks) {
    return (
      <div className="screen">
        <Topbar />
        <div className="container">
          <Spinner label="Loading the catalog…" />
        </div>
      </div>
    );
  }

  return (
    <div className="screen">
      <Topbar />
      <main className="container admin">
        <section className="admin-head">
          <div>
            <div className="eyebrow">Admin</div>
            <h1>Track catalog</h1>
            <p className="muted">
              Uploads accept generated or royalty-free audio only. New tracks get a deterministic
              synthetic WAV so the demo works offline.
            </p>
          </div>
          <button className="btn primary" onClick={() => setModal({ mode: 'create' })} type="button">
            + New track
          </button>
        </section>

        <div className="admin-toolbar">
          <input
            className="input search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Search title, artist, genre, key…"
          />
          <span className="muted small">
            {filtered.length} of {tracks.length} tracks
          </span>
        </div>

        <div className="catalog-table card">
          <div className="catalog-row catalog-head-row">
            <span>Track</span>
            <span>BPM</span>
            <span>Key</span>
            <span>Energy</span>
            <span>Length</span>
            <span>Audio</span>
            <span />
          </div>
          {filtered.map((track) => (
            <div className="catalog-row" key={track.id}>
              <div className="catalog-track">
                <strong>{track.title}</strong>
                <span className="muted small">
                  {track.artist}
                  {track.genre ? ` · ${track.genre}` : ''}
                </span>
              </div>
              <span>{fmt(track.acoustic?.bpm)}</span>
              <span>
                <span className="chip key">{track.acoustic?.camelotKey}</span>
              </span>
              <span className="energy-cell">
                <span className="energy-bar">
                  <span style={{ width: `${Math.round((track.acoustic?.energy || 0) * 100)}%` }} />
                </span>
                {fmt((track.acoustic?.energy || 0) * 100)}%
              </span>
              <span>{fmt(track.durationSeconds)}s</span>
              <span>
                {track.audioAssetUrl ? (
                  <audio className="mini-audio" controls preload="none" src={track.audioAssetUrl} />
                ) : (
                  <span className="muted small">none</span>
                )}
              </span>
              <div className="catalog-actions">
                <button
                  className="btn ghost small"
                  onClick={() => setUploadTarget(track)}
                  type="button"
                >
                  Audio
                </button>
                <button
                  className="btn ghost small"
                  onClick={() => setModal({ mode: 'edit', track })}
                  type="button"
                >
                  Edit
                </button>
                <button
                  className="btn ghost small danger"
                  onClick={() => remove(track)}
                  disabled={busy === track.id}
                  type="button"
                >
                  Delete
                </button>
              </div>
            </div>
          ))}
          {!filtered.length && (
            <Empty title="No tracks match" hint="Try a different search, or add a new track." />
          )}
        </div>
      </main>

      {modal && (
        <Modal
          title={modal.mode === 'create' ? 'New track' : `Edit ${modal.track.title}`}
          onClose={() => setModal(null)}
          wide
        >
          <TrackForm
            initial={modal.mode === 'edit' ? modal.track : null}
            busy={busy === 'save'}
            onCancel={() => setModal(null)}
            onSubmit={(body) =>
              modal.mode === 'create' ? create(body) : update(modal.track.id, body)
            }
          />
        </Modal>
      )}

      {uploadTarget && (
        <Modal title={`Upload audio · ${uploadTarget.title}`} onClose={() => setUploadTarget(null)}>
          <form className="stack" onSubmit={upload}>
            <p className="muted">
              WAV, MP3, or OGG up to 25 MB. Only upload audio you have rights to use — the demo
              ships with synthetic tones only.
            </p>
            <input
              className="input"
              type="file"
              accept="audio/*,.wav,.mp3,.ogg"
              onChange={(event) => setUploadFile(event.target.files?.[0] || null)}
              required
            />
            <div className="modal-actions">
              <button className="btn ghost" onClick={() => setUploadTarget(null)} type="button">
                Cancel
              </button>
              <button className="btn primary" disabled={!uploadFile || busy === 'upload'} type="submit">
                {busy === 'upload' ? 'Uploading…' : 'Upload'}
              </button>
            </div>
          </form>
        </Modal>
      )}

      {toast && <Toast message={toast.message} tone={toast.tone} onClose={() => setToast(null)} />}
    </div>
  );
}
