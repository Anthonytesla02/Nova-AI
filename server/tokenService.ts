export interface EphemeralTokenRequestOptions {
  model?: string;
  uses?: number;
  sessionTtlMinutes?: number;
  newSessionWindowSeconds?: number;
  nowMs?: number;
}

export interface EphemeralTokenResult {
  token: string;
  model: string;
  expireTime: string;
  newSessionExpireTime: string;
  wsEndpoint: string;
}

export const DEFAULT_GEMINI_LIVE_MODEL = 'gemini-3.8-live';
export const FALLBACK_GEMINI_LIVE_MODEL = 'gemini-4-live';
export const CONSTRAINED_WS_ENDPOINT =
  'wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained';

const ALLOWED_MODEL_REGEX = /^models\/[a-z0-9][a-z0-9.\-]{2,64}$|^[a-z0-9][a-z0-9.\-]{2,64}$/i;

export function normalizeLiveModelName(rawModel?: string): string {
  const cleaned = (rawModel ?? '').trim();
  if (!cleaned || !ALLOWED_MODEL_REGEX.test(cleaned)) {
    return DEFAULT_GEMINI_LIVE_MODEL;
  }
  return cleaned.startsWith('models/') ? cleaned.slice('models/'.length) : cleaned;
}

export function buildAuthTokenPayload(options: EphemeralTokenRequestOptions = {}) {
  const now = options.nowMs ?? Date.now();
  const uses = Math.max(1, Math.min(5, Math.floor(options.uses ?? 1)));
  const sessionTtlMinutes = Math.max(5, Math.min(60, Math.floor(options.sessionTtlMinutes ?? 30)));
  const windowSeconds = Math.max(30, Math.min(300, Math.floor(options.newSessionWindowSeconds ?? 120)));

  const expireTime = new Date(now + sessionTtlMinutes * 60_000).toISOString();
  const newSessionExpireTime = new Date(now + windowSeconds * 1000).toISOString();

  return {
    uses,
    expireTime,
    newSessionExpireTime,
  };
}

export async function mintGeminiLiveEphemeralToken(
  apiKey: string | undefined,
  options: EphemeralTokenRequestOptions = {}
): Promise<EphemeralTokenResult> {
  const cleanKey = (apiKey ?? '').trim();
  if (!cleanKey) {
    throw new Error('Server GEMINI_API_KEY is not configured in environment secrets.');
  }

  const model = normalizeLiveModelName(options.model);
  const payload = buildAuthTokenPayload(options);

  const endpoints = [
    'https://generativelanguage.googleapis.com/v1beta/auth_tokens',
    'https://generativelanguage.googleapis.com/v1alpha/auth_tokens',
  ];

  let lastError = 'Failed to mint Gemini Live ephemeral token.';
  for (const url of endpoints) {
    const response = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-goog-api-key': cleanKey,
        'User-Agent': 'aistudio-build',
      },
      body: JSON.stringify(payload),
    });

    const rawText = await response.text();
    if (response.ok) {
      const parsed = JSON.parse(rawText) as {
        name?: string;
        expireTime?: string;
        newSessionExpireTime?: string;
      };
      if (!parsed.name) {
        throw new Error('Gemini auth_tokens response missing token name.');
      }
      return {
        token: parsed.name,
        model,
        expireTime: parsed.expireTime ?? payload.expireTime,
        newSessionExpireTime: parsed.newSessionExpireTime ?? payload.newSessionExpireTime,
        wsEndpoint: CONSTRAINED_WS_ENDPOINT,
      };
    }

    lastError = `Gemini auth_tokens returned HTTP ${response.status}: ${rawText.slice(0, 260)}`;
    if (response.status !== 404) {
      break;
    }
  }

  throw new Error(lastError);
}
