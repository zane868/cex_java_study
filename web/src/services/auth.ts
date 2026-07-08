const SUPABASE_URL = 'https://gmfuorleragagsqbkajh.supabase.co';
const SESSION_KEY = 'youtiao.supabase.session';

export type SupabaseSession = {
  accessToken: string;
  expiresAt?: number;
};

export function handleSupabaseCallback() {
  if (!window.location.hash.includes('access_token=')) {
    return;
  }
  const params = new URLSearchParams(window.location.hash.slice(1));
  const accessToken = params.get('access_token');
  const expiresIn = Number(params.get('expires_in') || '0');
  if (accessToken) {
    const session: SupabaseSession = {
      accessToken,
      expiresAt: expiresIn > 0 ? Date.now() + expiresIn * 1000 : undefined,
    };
    window.localStorage.setItem(SESSION_KEY, JSON.stringify(session));
    window.history.replaceState(null, document.title, window.location.pathname + window.location.search);
  }
}

export function currentSession(): SupabaseSession | null {
  const raw = window.localStorage.getItem(SESSION_KEY);
  if (!raw) {
    return null;
  }
  const session = JSON.parse(raw) as SupabaseSession;
  if (session.expiresAt && Date.now() >= session.expiresAt) {
    window.localStorage.removeItem(SESSION_KEY);
    return null;
  }
  return session;
}

export function accessToken() {
  return currentSession()?.accessToken ?? null;
}

export function isLoggedIn() {
  return currentSession() !== null;
}

export type SessionUser = {
  id: string;
  email: string | null;
  name: string;
  avatarUrl: string | null;
  provider: 'github' | 'unknown';
};

function decodeJwtPayload(token: string): Record<string, unknown> | null {
  try {
    const base64 = token.split('.')[1]?.replace(/-/g, '+').replace(/_/g, '/');
    if (!base64) {
      return null;
    }
    const binary = atob(base64);
    const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
    return JSON.parse(new TextDecoder('utf-8').decode(bytes));
  } catch {
    return null;
  }
}

export function currentUser(): SessionUser | null {
  const token = accessToken();
  if (!token) {
    return null;
  }
  const payload = decodeJwtPayload(token);
  if (!payload) {
    return null;
  }

  const metadata = (payload.user_metadata ?? {}) as Record<string, unknown>;
  const appMetadata = (payload.app_metadata ?? {}) as Record<string, unknown>;
  const email = typeof payload.email === 'string' ? payload.email : null;
  const rawProvider = typeof appMetadata.provider === 'string' ? appMetadata.provider : 'unknown';
  const provider = rawProvider === 'github' ? rawProvider : 'unknown';
  const name =
    (typeof metadata.full_name === 'string' && metadata.full_name) ||
    (typeof metadata.name === 'string' && metadata.name) ||
    (typeof metadata.preferred_username === 'string' && metadata.preferred_username) ||
    (typeof metadata.user_name === 'string' && metadata.user_name) ||
    (email ? email.split('@')[0] : null) ||
    (typeof payload.sub === 'string' ? payload.sub.slice(0, 8) : '已登录用户');
  const avatarUrl =
    (typeof metadata.avatar_url === 'string' && metadata.avatar_url) ||
    (typeof metadata.picture === 'string' && metadata.picture) ||
    null;

  return {
    id: typeof payload.sub === 'string' ? payload.sub : 'unknown',
    email,
    name,
    avatarUrl,
    provider,
  };
}

export function sessionUserLabel() {
  return currentUser()?.name ?? null;
}

export function userInitial(name: string) {
  const first = [...name.trim()][0];
  return first ? first.toUpperCase() : 'U';
}

export function userDisplayId(userId: string) {
  return userId.replace(/-/g, '').slice(0, 8);
}

export function signInWithSupabase() {
  const redirectTo = `${window.location.origin}${window.location.pathname}${window.location.search}`;
  const url = new URL(`${SUPABASE_URL}/auth/v1/authorize`);
  url.searchParams.set('provider', 'github');
  url.searchParams.set('redirect_to', redirectTo);
  window.location.href = url.toString();
}

export function signOut() {
  window.localStorage.removeItem(SESSION_KEY);
}
