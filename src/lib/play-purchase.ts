import 'server-only';

import { createHash, createSign } from 'node:crypto';

import { getPrisma } from '@/lib/prisma';

/**
 * Is this Supporter purchase real? Asks Google Play (2026-12-14).
 *
 * Until now the site believed any app that said "this tag is a Supporter,
 * here is the purchase token". The repo is public and the app can be taken
 * apart, so anyone could send that with a made-up token; with a giveaway
 * ticket and a kept archive behind the badge, that stopped being harmless.
 *
 * With a Google Cloud service account that may read the app's orders
 * (`PLAY_SERVICE_ACCOUNT` in .env.production: its JSON key, plain or
 * base64), every token is checked once with the Play Developer API
 * (purchases.products.get) and the answer kept by the token's SHA-256 in
 * play_purchases. Without the key nothing is checked and nothing changes.
 *
 * States: paid; promo (a promo code); test (license testers and Google's
 * own review phones); refunded; pending (not paid yet); refused (Google does
 * not know the token: made up). A setup problem or Google being down gives
 * no answer (null), and the caller lets the purchase through: a real buyer
 * is never turned away because of us.
 */

export const PLAY_PACKAGE = 'net.brawlzone.bubble';
export const PLAY_PRODUCT = 'remove_ads';
const SCOPE = 'https://www.googleapis.com/auth/androidpublisher';
/** A good answer is asked again after a week (refunds); a refusal is kept. */
const RECHECK_MS = 7 * 86_400_000;

export type PurchaseState = 'paid' | 'promo' | 'test' | 'refunded' | 'pending' | 'refused';

/** States that count as a Supporter who paid or was given it (draws, kept games). */
export const GOOD_STATES: readonly PurchaseState[] = ['paid', 'promo'];
/** States that are refused outright. Test purchases pass, but never win. */
export const BAD_STATES: readonly PurchaseState[] = ['refunded', 'pending', 'refused'];

interface ServiceKey {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

export function readServiceKey(raw: string | undefined = process.env.PLAY_SERVICE_ACCOUNT): ServiceKey | null {
  if (!raw || !raw.trim()) return null;
  try {
    const text = raw.trim().startsWith('{') ? raw : Buffer.from(raw.trim(), 'base64').toString('utf8');
    const key = JSON.parse(text) as Partial<ServiceKey>;
    return typeof key.client_email === 'string' && typeof key.private_key === 'string' ? (key as ServiceKey) : null;
  } catch {
    return null;
  }
}

export function playCheckOn(): boolean {
  return readServiceKey() !== null;
}

/** Google's answer as a state, or null when it is no answer about the purchase. Pure. */
export function verdictFor(status: number, body: unknown): PurchaseState | null {
  if (status === 400 || status === 404 || status === 410) return 'refused';
  if (status !== 200 || !body || typeof body !== 'object') return null;
  const b = body as { purchaseState?: unknown; purchaseType?: unknown };
  if (b.purchaseState === 1) return 'refunded';
  if (b.purchaseState === 2) return 'pending';
  if (b.purchaseState !== 0 && b.purchaseState !== undefined) return null;
  if (b.purchaseType === 0) return 'test';
  if (b.purchaseType === 1) return 'promo';
  return 'paid';
}

const b64url = (v: string | Buffer) => Buffer.from(v).toString('base64url');

let access: { token: string; until: number; email: string } | null = null;

async function accessToken(key: ServiceKey): Promise<string | null> {
  if (access && access.email === key.client_email && access.until > Date.now() + 60_000) return access.token;
  const now = Math.floor(Date.now() / 1000);
  const aud = key.token_uri || 'https://oauth2.googleapis.com/token';
  const head = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claims = b64url(JSON.stringify({ iss: key.client_email, scope: SCOPE, aud, iat: now, exp: now + 3600 }));
  const signer = createSign('RSA-SHA256');
  signer.update(`${head}.${claims}`);
  const jwt = `${head}.${claims}.${b64url(signer.sign(key.private_key))}`;
  const res = await fetch(aud, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: jwt }),
    signal: AbortSignal.timeout(8000),
  });
  if (!res.ok) return null;
  const j = (await res.json()) as { access_token?: string; expires_in?: number };
  if (!j.access_token) return null;
  access = { token: j.access_token, until: Date.now() + (j.expires_in ?? 3600) * 1000, email: key.client_email };
  return j.access_token;
}

/** One question to Google: the HTTP status and body, or null when it could not be asked. */
export async function askGoogle(token: string): Promise<{ status: number; body: unknown } | null> {
  const key = readServiceKey();
  if (!key) return null;
  try {
    const bearer = await accessToken(key);
    if (!bearer) return { status: 401, body: null };
    const url =
      `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PLAY_PACKAGE}` +
      `/purchases/products/${PLAY_PRODUCT}/tokens/${encodeURIComponent(token)}`;
    const res = await fetch(url, { headers: { authorization: `Bearer ${bearer}` }, signal: AbortSignal.timeout(8000) });
    const body: unknown = await res.json().catch(() => null);
    return { status: res.status, body };
  } catch {
    return null;
  }
}

/**
 * What Google says about this token, asked at most once a week (a refusal
 * stays), or null without the key or without an answer.
 */
export async function purchaseVerdict(token: string): Promise<PurchaseState | null> {
  if (!playCheckOn()) return null;
  const prisma = getPrisma();
  // The same SHA-256 as lib/bubble-supporter's tokenHash (not imported: it imports this file).
  const hash = createHash('sha256').update(token).digest('hex');
  const row = prisma ? await prisma.playPurchase.findUnique({ where: { tokenHash: hash } }).catch(() => null) : null;
  if (row && (row.state === 'refused' || Date.now() - row.checkedAt.getTime() < RECHECK_MS)) return row.state as PurchaseState;
  const reply = await askGoogle(token);
  const state = reply ? verdictFor(reply.status, reply.body) : null;
  if (state && prisma) {
    await prisma.playPurchase
      .upsert({ where: { tokenHash: hash }, create: { tokenHash: hash, state }, update: { state, checkedAt: new Date() } })
      .catch(() => undefined);
  }
  return state ?? (row?.state as PurchaseState | undefined) ?? null;
}
