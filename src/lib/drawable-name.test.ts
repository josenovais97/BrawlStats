import assert from 'node:assert/strict';
import { test } from 'node:test';

import { drawableName, isRtlLang } from './drawable-name';

test('names the renderer can draw are left alone', () => {
  for (const name of ['Bo', 'Шелли', 'シェリー', 'ʙᴏss ツ', '꧁ Leon ꧂', '🔥']) assert.equal(drawableName(name, '#TAG'), name);
});

test('a right-to-left name gives way to the fallback, or to what is left of it', () => {
  assert.equal(drawableName('البرونزي', '#TAG'), '#TAG');
  assert.equal(drawableName('שלום', '#TAG'), '#TAG');
  assert.equal(drawableName('علي x', '#TAG'), '#TAG');
  assert.equal(drawableName('Ali علي 07', '#TAG'), 'Ali 07');
});

test('right-to-left app languages', () => {
  for (const code of ['ar', 'he', 'iw', 'ar-EG']) assert.equal(isRtlLang(code), true);
  for (const code of ['en', 'tr', 'pt-BR', 'ja', null, undefined]) assert.equal(isRtlLang(code), false);
});
