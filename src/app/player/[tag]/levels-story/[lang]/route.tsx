import { levelsStory } from '@/lib/levels-story';

/** A player's brawler levels as a phone story; see lib/levels-story. */
export const dynamic = 'force-dynamic';

export async function GET(_request: Request, { params }: { params: Promise<{ tag: string; lang: string }> }) {
  const { tag, lang } = await params;
  return levelsStory(tag, lang);
}
