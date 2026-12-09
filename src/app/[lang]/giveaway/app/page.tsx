import type { Metadata } from 'next';
import { notFound } from 'next/navigation';

import EnglishPage, { generateMetadata as englishMetadata } from '@/app/giveaway/app/page';
import { isIntlLocale } from '@/lib/i18n';
import { routePath, translateMetadata } from '@/lib/i18n-metadata';
import { setRequestLocale } from '@/lib/request-locale';

/* `/giveaway/app` in Spanish or Portuguese: the English page with the language set (see lib/i18n). Written by hand from the daily challenge's (its English page has generateMetadata). */
export const revalidate = 3600;

/* Runtime ISR: AGENTS.md trap 1. */
export async function generateStaticParams() {
  return [];
}

type Props = { params: Promise<{ lang: string }> } & Record<string, unknown>;

async function language(props: Props) {
  const { lang } = await props.params;
  if (!isIntlLocale(lang)) notFound();
  setRequestLocale(lang);
  return lang;
}

export async function generateMetadata(props: Props): Promise<Metadata> {
  const lang = await language(props);
  const path = routePath('/giveaway/app', (await props.params) as Record<string, string | string[]>);
  return translateMetadata(englishMetadata(), lang, path);
}

export default async function IntlPage(props: Props) {
  await language(props);
  return <EnglishPage />;
}
