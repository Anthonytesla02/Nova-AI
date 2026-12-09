import 'dotenv/config';
import express, { Request, Response } from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import { mintGeminiLiveEphemeralToken } from './server/tokenService.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const PORT = Number(process.env.PORT || 3000);
const isProduction = process.env.NODE_ENV === 'production';

// Lightweight per-IP sliding-window rate limiter for ephemeral token minting
const tokenRateBuckets = new Map<string, number[]>();
const RATE_WINDOW_MS = 60_000;
const RATE_MAX_REQUESTS = 20;

function checkTokenRateLimit(ip: string): boolean {
  const now = Date.now();
  const timestamps = (tokenRateBuckets.get(ip) ?? []).filter((ts) => now - ts < RATE_WINDOW_MS);
  if (timestamps.length >= RATE_MAX_REQUESTS) {
    tokenRateBuckets.set(ip, timestamps);
    return false;
  }
  timestamps.push(now);
  tokenRateBuckets.set(ip, timestamps);
  return true;
}

async function startServer() {
  const app = express();
  app.set('trust proxy', 1);
  app.use(express.json({ limit: '64kb' }));

  app.get('/api/health', (_req: Request, res: Response) => {
    res.json({
      ok: true,
      liveTokenMintReady: Boolean(process.env.GEMINI_API_KEY?.trim()),
    });
  });

  app.post('/api/gemini-live/token', async (req: Request, res: Response) => {
    const clientIp = req.ip || 'unknown';
    if (!checkTokenRateLimit(clientIp)) {
      res.status(429).json({ error: 'Too many token requests. Please wait a moment.' });
      return;
    }

    try {
      const requestedModel = typeof req.body?.model === 'string' ? req.body.model : undefined;
      const result = await mintGeminiLiveEphemeralToken(process.env.GEMINI_API_KEY, {
        model: requestedModel,
        uses: 1,
        sessionTtlMinutes: 30,
        newSessionWindowSeconds: 120,
      });
      res.json(result);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to mint Gemini Live token.';
      const status = message.includes('not configured') ? 503 : 502;
      res.status(status).json({ error: message });
    }
  });

  if (!isProduction) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req: Request, res: Response) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Nova companion server & token endpoint listening on http://0.0.0.0:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start Nova server:', err);
  process.exit(1);
});
