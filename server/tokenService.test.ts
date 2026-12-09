import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildAuthTokenPayload,
  CONSTRAINED_WS_ENDPOINT,
  DEFAULT_GEMINI_LIVE_MODEL,
  mintGeminiLiveEphemeralToken,
  normalizeLiveModelName,
} from './tokenService.ts';

test('normalizeLiveModelName enforces valid live identifiers and defaults to gemini-3.8-live', () => {
  assert.equal(normalizeLiveModelName(undefined), DEFAULT_GEMINI_LIVE_MODEL);
  assert.equal(normalizeLiveModelName('models/gemini-4-live'), 'gemini-4-live');
  assert.equal(normalizeLiveModelName('gemini-3.8-live'), 'gemini-3.8-live');
  assert.equal(normalizeLiveModelName('invalid model id with spaces!'), DEFAULT_GEMINI_LIVE_MODEL);
});

test('buildAuthTokenPayload computes constrained single-use ISO timestamps cleanly', () => {
  const now = Date.UTC(2026, 11, 9, 10, 0, 0);
  const payload = buildAuthTokenPayload({
    nowMs: now,
    uses: 1,
    sessionTtlMinutes: 30,
    newSessionWindowSeconds: 120,
  });
  assert.equal(payload.uses, 1);
  assert.equal(payload.newSessionExpireTime, '2026-12-09T10:02:00.000Z');
  assert.equal(payload.expireTime, '2026-12-09T10:30:00.000Z');
  assert.ok(CONSTRAINED_WS_ENDPOINT.includes('BidiGenerateContentConstrained'));
});

test('mintGeminiLiveEphemeralToken rejects missing server key explicitly', async () => {
  await assert.rejects(
    () => mintGeminiLiveEphemeralToken('', { model: 'gemini-3.8-live' }),
    /not configured/i
  );
});
