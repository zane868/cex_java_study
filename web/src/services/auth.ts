import { createClient, type Session, type SupabaseClient } from '@supabase/supabase-js';

const SESSION_KEY = 'youtiao.supabase.session';
const SUPABASE_STORAGE_KEY = 'youtiao.supabase.auth';
const AUTH_STATE_EVENT = 'youtiao:auth-state-change';
const AUTH_NEXT_KEY = 'youtiao.supabase.auth-next';

type AuthConfig = {
  supabaseUrl: string;
  publishableKey: string;
};

export type SupabaseSession = {
  accessToken: string;
  expiresAt?: number;
};

let clientPromise: Promise<SupabaseClient> | null = null;
let authListenerRegistered = false;

async function authConfig(): Promise<AuthConfig> {
  const response = await fetch('/api/auth/config', { cache: 'no-store' });
  if (!response.ok) {
    throw new Error(`Supabase 登录配置不可用：${response.status}`);
  }
  const config = (await response.json()) as AuthConfig;
  if (!config.supabaseUrl || !config.publishableKey) {
    throw new Error('Supabase 登录配置不完整');
  }
  return config;
}

async function supabaseClient() {
  if (!clientPromise) {
    clientPromise = authConfig().then((config) => createClient(config.supabaseUrl, config.publishableKey, {
      auth: {
        flowType: 'pkce',
        persistSession: true,
        autoRefreshToken: true,
        detectSessionInUrl: false,
        storageKey: SUPABASE_STORAGE_KEY,
      },
    }));
  }
  const client = await clientPromise;
  if (!authListenerRegistered) {
    authListenerRegistered = true;
    client.auth.onAuthStateChange((_event, session) => {
      persistSession(session);
    });
  }
  return client;
}

function persistSession(session: Session | null) {
  if (!session) {
    window.localStorage.removeItem(SESSION_KEY);
  } else {
    const cached: SupabaseSession = {
      accessToken: session.access_token,
      expiresAt: session.expires_at ? session.expires_at * 1000 : undefined,
    };
    window.localStorage.setItem(SESSION_KEY, JSON.stringify(cached));
  }
  window.dispatchEvent(new Event(AUTH_STATE_EVENT));
}

export async function initializeSupabaseAuth() {
  const client = await supabaseClient();
  const code = new URLSearchParams(window.location.search).get('code');
  if (code) {
    const { data, error } = await client.auth.exchangeCodeForSession(code);
    if (error) {
      throw error;
    }
    persistSession(data.session);
    return data.session;
  }

  const { data, error } = await client.auth.getSession();
  if (error) {
    throw error;
  }
  persistSession(data.session);
  return data.session;
}

// 兼容旧页面调用；OAuth 回调处理现在由 initializeSupabaseAuth 的 PKCE 流程完成。
export function handleSupabaseCallback() {
  return initializeSupabaseAuth();
}

export function currentSession(): SupabaseSession | null {
  const raw = window.localStorage.getItem(SESSION_KEY);
  if (!raw) {
    return null;
  }
  try {
    const session = JSON.parse(raw) as SupabaseSession;
    if (!session.accessToken || (session.expiresAt && Date.now() >= session.expiresAt)) {
      window.localStorage.removeItem(SESSION_KEY);
      return null;
    }
    return session;
  } catch {
    window.localStorage.removeItem(SESSION_KEY);
    return null;
  }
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
    const padded = base64.padEnd(Math.ceil(base64.length / 4) * 4, '=');
    const binary = atob(padded);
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

export async function signInWithSupabase() {
  const client = await supabaseClient();
  const next = `${window.location.pathname}${window.location.search}`;
  window.sessionStorage.setItem(AUTH_NEXT_KEY, next.startsWith('/auth/callback') ? '/trade' : next);
  const { error } = await client.auth.signInWithOAuth({
    provider: 'github',
    options: {
      redirectTo: `${window.location.origin}/auth/callback`,
    },
  });
  if (error) {
    throw error;
  }
}

export function consumeAuthNext() {
  const next = window.sessionStorage.getItem(AUTH_NEXT_KEY) || '/trade';
  window.sessionStorage.removeItem(AUTH_NEXT_KEY);
  return next.startsWith('/') && !next.startsWith('//') ? next : '/trade';
}

export async function signOut() {
  try {
    const client = await supabaseClient();
    await client.auth.signOut();
  } finally {
    persistSession(null);
  }
}

export function subscribeAuthState(listener: () => void) {
  window.addEventListener(AUTH_STATE_EVENT, listener);
  return () => window.removeEventListener(AUTH_STATE_EVENT, listener);
}
