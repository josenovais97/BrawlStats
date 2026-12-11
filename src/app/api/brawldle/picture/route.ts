import { after } from 'next/server';

import { brawldleRoster } from '@/lib/brawldle-data';
import { PICTURE_MODES, PICTURE_TRIES, type PictureMode, pictureAnswer, pictureImage } from '@/lib/brawldle-picture';

/**
 * Today's picture for the Shadow or Zoom puzzle, after `step` wrong guesses.
 *
 * Cut on the server so the browser never sees a URL or a pixel that names the
 * brawler before the puzzle is over. The date is the server's, as in the guess
 * endpoint; the client adds `d` only so a cached image from yesterday is never
 * shown today.
 *
 * Asking for step 6 shows the answer. That is the same as giving up, which the
 * board offers anyway, so there is nothing here worth guarding.
 */

export const dynamic = 'force-dynamic';

export async function GET(request: Request) {
  const params = new URL(request.url).searchParams;
  const mode = params.get('mode') as PictureMode;
  const step = Math.max(0, Math.min(PICTURE_TRIES, Math.floor(Number(params.get('step') ?? '0')) || 0));
  if (!PICTURE_MODES.includes(mode)) {
    return Response.json({ error: 'unknown mode' }, { status: 400 });
  }

  const date = new Date().toISOString().slice(0, 10);
  const roster = await brawldleRoster().catch(() => []);
  const answer = await pictureAnswer(mode, date, roster).catch(() => null);
  const image = answer ? await pictureImage(mode, answer, date, step).catch(() => null) : null;
  if (!image) {
    return Response.json({ error: 'no puzzle today' }, { status: 503, headers: { 'cache-control': 'no-store' } });
  }

  // The picture a wrong guess asks for next, drawn while the player thinks.
  if (answer && step < PICTURE_TRIES) after(() => pictureImage(mode, answer, date, step + 1).catch(() => null));

  return new Response(new Uint8Array(image), {
    headers: {
      'content-type': 'image/webp',
      // Private, and kept only when the page and the server agree on the day:
      // a phone with a wrong clock must not hold today's picture as tomorrow's.
      'cache-control': params.get('d') === date ? 'private, max-age=21600' : 'no-store',
    },
  });
}
