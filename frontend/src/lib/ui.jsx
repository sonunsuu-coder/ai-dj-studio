import { useEffect } from 'react';

export const ROLE_LABEL = {
  HOST: 'Host',
  CO_DJ: 'Co-DJ',
  LISTENER: 'Listener',
  ADMIN: 'Admin'
};

export const roleLabel = (role) => ROLE_LABEL[role] || role || 'Guest';

export const fmt = (value, digits = 0) => {
  const number = Number(value);
  return Number.isFinite(number) ? number.toFixed(digits) : '—';
};

export const fmtTime = (seconds) => {
  const total = Math.max(0, Math.round(Number(seconds) || 0));
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  return `${mins}:${String(secs).padStart(2, '0')}`;
};

export const sentimentClass = (bucket) =>
  bucket === 'positive' ? 'pos' : bucket === 'negative' ? 'neg' : 'neu';

export const statusClass = (status) => String(status || '').toLowerCase();

export const timeAgo = (timestamp) => {
  if (!timestamp) return '';
  const diff = Math.max(0, Date.now() - Number(timestamp));
  if (diff < 45_000) return 'just now';
  if (diff < 3_600_000) return `${Math.round(diff / 60_000)}m ago`;
  if (diff < 86_400_000) return `${Math.round(diff / 3_600_000)}h ago`;
  return `${Math.round(diff / 86_400_000)}d ago`;
};

export function Spinner({ label = 'Loading…' }) {
  return (
    <div className="spinner-wrap">
      <span className="spinner" />
      <span>{label}</span>
    </div>
  );
}

export function Empty({ title = 'Nothing here yet', hint }) {
  return (
    <div className="empty">
      <div className="empty-title">{title}</div>
      {hint && <div className="empty-hint">{hint}</div>}
    </div>
  );
}

export function Toast({ message, tone = 'info', onClose }) {
  useEffect(() => {
    const timer = setTimeout(onClose, 4800);
    return () => clearTimeout(timer);
  }, [message, onClose]);
  return (
    <button className={`toast ${tone}`} onClick={onClose} type="button">
      <span className="toast-dot" />
      {message}
    </button>
  );
}

export function Modal({ title, onClose, children, wide = false }) {
  useEffect(() => {
    const onKey = (event) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div
      className="modal-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className={`modal ${wide ? 'wide' : ''}`} role="dialog" aria-modal="true">
        <div className="modal-head">
          <h3>{title}</h3>
          <button className="btn icon" onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>
        <div className="modal-body">{children}</div>
      </div>
    </div>
  );
}

export function Field({ label, hint, children }) {
  return (
    <label className="field">
      <span className="label">{label}</span>
      {children}
      {hint && <span className="hint">{hint}</span>}
    </label>
  );
}

export function Sparkline({ points = [] }) {
  if (!points.length) return <div className="spark-empty">No sentiment samples yet</div>;
  const width = 320;
  const height = 64;
  const scores = points.map((point) => Math.max(-1, Math.min(1, point.score)));
  const step = scores.length > 1 ? width / (scores.length - 1) : width;
  const coords = scores.map((score, index) => {
    const x = index * step;
    const y = height - ((score + 1) / 2) * height;
    return `${x.toFixed(1)},${y.toFixed(1)}`;
  });
  return (
    <svg className="sparkline" viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none">
      <line x1="0" y1={height / 2} x2={width} y2={height / 2} className="spark-mid" />
      <polyline points={coords.join(' ')} className="spark-line" />
    </svg>
  );
}
