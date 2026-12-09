import { createContext, useContext, useEffect, useMemo, useState } from 'react';
import { api } from './api';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [tokens, setTokensState] = useState(() => api.getTokens());
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const sync = () => setTokensState(api.getTokens());
    window.addEventListener('aidj-auth', sync);
    (async () => {
      if (api.getTokens()?.accessToken) {
        try {
          const me = await api.me();
          api.updateUser(me);
        } catch {
          api.setTokens(null);
        }
      }
      setReady(true);
    })();
    return () => window.removeEventListener('aidj-auth', sync);
  }, []);

  const value = useMemo(
    () => ({
      user: tokens?.user || null,
      token: tokens?.accessToken || null,
      ready,
      login: async (email, password) => {
        const next = await api.login(email, password);
        return next.user;
      },
      register: async (email, displayName, password) => {
        const next = await api.register(email, displayName, password);
        return next.user;
      },
      logout: async () => {
        await api.logout();
      },
      refreshUser: async () => {
        const me = await api.me();
        api.updateUser(me);
        return me;
      }
    }),
    [tokens, ready]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  return useContext(AuthContext);
}
