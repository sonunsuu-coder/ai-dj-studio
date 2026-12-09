import { useState } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../auth';

const DEMO_ACCOUNTS = [
  { label: 'Host', name: 'DJ Vega', email: 'host@aidj.local', password: 'Password123!', tone: 'host' },
  { label: 'Co-DJ', name: 'Kai Pulse', email: 'codj@aidj.local', password: 'Password123!', tone: 'co' },
  { label: 'Listener', name: 'Mina', email: 'listener1@aidj.local', password: 'Password123!', tone: 'listener' },
  { label: 'Admin', name: 'Nova Admin', email: 'admin@aidj.local', password: 'Admin123!', tone: 'admin' }
];

export default function Login() {
  const { user, login, register } = useAuth();
  const [mode, setMode] = useState('login');
  const [form, setForm] = useState({ email: '', displayName: '', password: '' });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to="/dashboard" replace />;

  const submit = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      if (mode === 'login') {
        await login(form.email, form.password);
      } else {
        await register(form.email, form.displayName, form.password);
      }
    } catch (err) {
      setError(err.message || 'Could not sign in');
    } finally {
      setBusy(false);
    }
  };

  const demo = async (account) => {
    setBusy(true);
    setError('');
    try {
      await login(account.email, account.password);
    } catch (err) {
      setError(err.message || 'Could not sign in');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth-screen">
      <section className="auth-hero">
        <div className="brand large">
          <span className="brand-mark">◉</span>
          <span>
            AI DJ <em>STUDIO</em>
          </span>
        </div>
        <div className="hero-copy">
          <div className="eyebrow">Collaborative live sets</div>
          <h1>
            The crowd picks the vibe.
            <br />
            <span className="gradient-text">The AI keeps it seamless.</span>
          </h1>
          <p>
            Vote the queue, read the room's sentiment, and let the AI DJ find harmonically
            compatible transitions — in real time, with every listener in sync.
          </p>
        </div>
        <div className="hero-features">
          <div className="hero-feature">
            <span className="feature-icon">≈</span>
            <div>
              <strong>Harmonic segue engine</strong>
              <span>Camelot + BPM constraints enforced on every transition.</span>
            </div>
          </div>
          <div className="hero-feature">
            <span className="feature-icon">◍</span>
            <div>
              <strong>Sentiment-aware room</strong>
              <span>Chat is scored live; the DJ sees the mood, not just the messages.</span>
            </div>
          </div>
          <div className="hero-feature">
            <span className="feature-icon">⚡</span>
            <div>
              <strong>Soundclash votes</strong>
              <span>Two to four tracks enter. The room decides what plays next.</span>
            </div>
          </div>
        </div>
        <div className="hero-equalizer" aria-hidden="true">
          {Array.from({ length: 28 }).map((_, index) => (
            <span key={index} style={{ animationDelay: `${(index % 7) * 0.11}s` }} />
          ))}
        </div>
        <div className="hero-foot">Synthetic demo audio · no licensed recordings</div>
      </section>

      <section className="auth-panel">
        <div className="auth-card">
          <div className="auth-tabs">
            <button
              className={mode === 'login' ? 'active' : ''}
              onClick={() => {
                setMode('login');
                setError('');
              }}
              type="button"
            >
              Sign in
            </button>
            <button
              className={mode === 'register' ? 'active' : ''}
              onClick={() => {
                setMode('register');
                setError('');
              }}
              type="button"
            >
              Create account
            </button>
          </div>

          <form className="auth-form" onSubmit={submit}>
            {mode === 'register' && (
              <label className="field">
                <span className="label">Display name</span>
                <input
                  className="input"
                  value={form.displayName}
                  onChange={(event) => setForm({ ...form, displayName: event.target.value })}
                  placeholder="How the room sees you"
                  autoComplete="nickname"
                  required
                  minLength={2}
                  maxLength={80}
                />
              </label>
            )}
            <label className="field">
              <span className="label">Email</span>
              <input
                className="input"
                type="email"
                value={form.email}
                onChange={(event) => setForm({ ...form, email: event.target.value })}
                placeholder="you@example.com"
                autoComplete="email"
                required
              />
            </label>
            <label className="field">
              <span className="label">Password</span>
              <input
                className="input"
                type="password"
                value={form.password}
                onChange={(event) => setForm({ ...form, password: event.target.value })}
                placeholder={mode === 'register' ? 'At least 8 characters' : 'Your password'}
                autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                required
                minLength={mode === 'register' ? 8 : undefined}
              />
            </label>
            {error && <div className="form-error">{error}</div>}
            <button className="btn primary wide" disabled={busy} type="submit">
              {busy ? 'Connecting…' : mode === 'login' ? 'Enter the studio' : 'Create my account'}
            </button>
          </form>

          <div className="demo-block">
            <div className="demo-head">
              <span>One-click demo accounts</span>
              <span className="muted small">dev only</span>
            </div>
            <div className="demo-grid">
              {DEMO_ACCOUNTS.map((account) => (
                <button
                  key={account.email}
                  className={`demo-btn ${account.tone}`}
                  onClick={() => demo(account)}
                  disabled={busy}
                  type="button"
                >
                  <strong>{account.label}</strong>
                  <span>{account.name}</span>
                </button>
              ))}
            </div>
            <p className="demo-note">
              Host and Co-DJ can run the console. Listeners can queue, vote, chat, and join
              Soundclash. Admin manages the catalog.
            </p>
          </div>
        </div>
      </section>
    </div>
  );
}
