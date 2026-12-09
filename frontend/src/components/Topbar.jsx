import { useNavigate } from 'react-router-dom';
import { useAuth } from '../auth';
import { roleLabel } from '../lib/ui';

export default function Topbar({ children }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  return (
    <header className="topbar">
      <button className="brand" onClick={() => navigate('/dashboard')} type="button">
        <span className="brand-mark">◉</span>
        <span>
          AI DJ <em>STUDIO</em>
        </span>
      </button>
      <div className="topbar-right">
        {children}
        {user?.role === 'ADMIN' && (
          <button className="btn ghost small" onClick={() => navigate('/admin')} type="button">
            Catalog
          </button>
        )}
        <span className={`role-badge role-${String(user?.role || '').toLowerCase()}`}>
          {roleLabel(user?.role)}
        </span>
        <span className="user-chip">{user?.displayName}</span>
        <button
          className="btn ghost small"
          onClick={async () => {
            await logout();
            navigate('/login');
          }}
          type="button"
        >
          Sign out
        </button>
      </div>
    </header>
  );
}
