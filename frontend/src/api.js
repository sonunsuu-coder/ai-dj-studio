const API_BASE = import.meta.env.VITE_API_BASE || '/api/v1';
const TOKEN_KEY = 'aidj.tokens';
let refreshPromise = null;

export class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

export function getTokens() {
  try {
    return JSON.parse(localStorage.getItem(TOKEN_KEY));
  } catch {
    return null;
  }
}

export function setTokens(tokens) {
  if (tokens) localStorage.setItem(TOKEN_KEY, JSON.stringify(tokens));
  else localStorage.removeItem(TOKEN_KEY);
  window.dispatchEvent(new Event('aidj-auth'));
}

export function updateUser(user) {
  const tokens = getTokens();
  if (tokens) setTokens({ ...tokens, user });
}

async function refreshTokens() {
  if (!refreshPromise) {
    refreshPromise = (async () => {
      const tokens = getTokens();
      if (!tokens?.refreshToken) return false;
      try {
        const res = await fetch(`${API_BASE}/auth/refresh`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken: tokens.refreshToken })
        });
        if (!res.ok) {
          setTokens(null);
          return false;
        }
        setTokens(await res.json());
        return true;
      } catch {
        setTokens(null);
        return false;
      } finally {
        refreshPromise = null;
      }
    })();
  }
  return refreshPromise;
}

async function request(path, { method = 'GET', body, auth = true } = {}) {
  const tokens = getTokens();
  const headers = {};
  if (body !== undefined && !(body instanceof FormData)) headers['Content-Type'] = 'application/json';
  if (auth && tokens?.accessToken) headers.Authorization = `Bearer ${tokens.accessToken}`;

  const res = await fetch(`${API_BASE}${path}`, {
    method,
    headers,
    body: body instanceof FormData ? body : body !== undefined ? JSON.stringify(body) : undefined
  });

  if (res.status === 401 && auth && tokens?.refreshToken) {
    if (await refreshTokens()) return request(path, { method, body, auth });
  }

  if (!res.ok) {
    const payload = await res.json().catch(() => null);
    throw new ApiError(
      payload?.error?.message || `Request failed (${res.status})`,
      res.status,
      payload?.error?.code
    );
  }

  if (res.status === 204) return null;
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

export const api = {
  getTokens,
  setTokens,
  updateUser,
  login: (email, password) =>
    request('/auth/login', { method: 'POST', body: { email, password }, auth: false }).then((tokens) => {
      setTokens(tokens);
      return tokens;
    }),
  register: (email, displayName, password) =>
    request('/auth/register', {
      method: 'POST',
      body: { email, displayName, password },
      auth: false
    }).then((tokens) => {
      setTokens(tokens);
      return tokens;
    }),
  logout: async () => {
    const tokens = getTokens();
    try {
      if (tokens?.refreshToken) {
        await request('/auth/logout', { method: 'POST', body: { refreshToken: tokens.refreshToken } });
      }
    } finally {
      setTokens(null);
    }
  },
  me: () => request('/auth/me'),
  tracks: () => request('/tracks'),
  track: (id) => request(`/tracks/${id}`),
  dashboard: () => request('/me/dashboard'),
  recommendations: (limit = 10) => request(`/me/recommendations?limit=${limit}`),
  taste: () => request('/me/taste'),
  history: () => request('/me/history'),
  lounge: (id) => request(`/lounges/${id}`),
  loungeByInvite: (code) => request(`/lounges/invites/${encodeURIComponent(code)}`),
  join: (inviteCode) => request('/lounges/join', { method: 'POST', body: { inviteCode } }),
  createLounge: (body) => request('/lounges', { method: 'POST', body }),
  startLounge: (id) => request(`/lounges/${id}/start`, { method: 'POST' }),
  endLounge: (id) => request(`/lounges/${id}/end`, { method: 'POST' }),
  lockLounge: (id, locked) => request(`/lounges/${id}/lock`, { method: 'PATCH', body: { locked } }),
  changeRole: (id, userId, role) =>
    request(`/lounges/${id}/roles`, { method: 'PATCH', body: { userId, role } }),
  transferHost: (id, userId) =>
    request(`/lounges/${id}/transfer-host`, { method: 'POST', body: { userId } }),
  muteParticipant: (id, userId, muted) =>
    request(`/lounges/${id}/moderation/mute`, { method: 'PATCH', body: { userId, muted } }),
  removeParticipant: (id, userId) =>
    request(`/lounges/${id}/moderation/remove`, { method: 'POST', body: { userId } }),
  chatHistory: (id, limit = 80) => request(`/lounges/${id}/chat?limit=${limit}`),
  analytics: (id) => request(`/lounges/${id}/analytics`),
  segue: (id, body) => request(`/lounges/${id}/ai/segue`, { method: 'POST', body }),
  adminCreateTrack: (body) => request('/admin/tracks', { method: 'POST', body }),
  adminUpdateTrack: (id, body) => request(`/admin/tracks/${id}`, { method: 'PUT', body }),
  adminDeleteTrack: (id) => request(`/admin/tracks/${id}`, { method: 'DELETE' }),
  adminUploadAudio: (id, file) => {
    const form = new FormData();
    form.append('file', file);
    return request(`/admin/tracks/${id}/audio`, { method: 'POST', body: form });
  }
};

export function wsUrl(loungeId) {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  const token = getTokens()?.accessToken || '';
  return `${proto}://${location.host}/ws/lounges/${encodeURIComponent(loungeId)}?token=${encodeURIComponent(token)}`;
}
