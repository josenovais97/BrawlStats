/**
 * Is the Google Play check set up? (lib/play-purchase, 2026-12-14)
 *
 *   docker compose run --rm -T sampler node --import tsx --conditions=react-server scripts/play-check.ts
 *
 * Asks Google about a token that cannot exist. "refused" (400/404) means the
 * key works and may read the app's purchases; 401/403 means the key or its
 * Play Console permission is not there yet (Google can take up to a day
 * after the invite). Prints statuses only, never the key.
 */
import { askGoogle, playCheckOn, verdictFor } from '@/lib/play-purchase';

async function main() {
  if (!playCheckOn()) {
    console.log('PLAY_SERVICE_ACCOUNT is not set (or not a service account key): nothing is checked.');
    process.exitCode = 1;
    return;
  }
  const reply = await askGoogle('brawlzone-setup-check-not-a-real-token');
  if (!reply) {
    console.log('Google could not be asked (network).');
    process.exitCode = 1;
    return;
  }
  const verdict = verdictFor(reply.status, reply.body);
  const why = (reply.body as { error?: { message?: string } } | null)?.error?.message ?? '';
  console.log(`HTTP ${reply.status} -> ${verdict ?? 'no answer'}${why ? `: ${why.slice(0, 200)}` : ''}`);
  console.log(verdict === 'refused' ? 'OK: the check works.' : 'Not working yet.');
  if (verdict !== 'refused') process.exitCode = 1;
}

main();
