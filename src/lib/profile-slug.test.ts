import assert from 'node:assert/strict';
import { test } from 'node:test';

import { isSlug, slugBase, slugCandidate } from './profile-slug';

test('a slug is the name in plain letters', () => {
  assert.equal(slugBase('Woody', '#2U9CUY8VJ'), 'woody');
  assert.equal(slugBase('José Ñandú ⚡', '#X'), 'josenandu');
  assert.equal(slugBase('Дмитрий', '#X'), 'dmitriy');
  assert.equal(slugBase('Işık', '#X'), 'isik');
  assert.equal(slugBase('xX_Pro Gamer_Xx 2026!!', '#X'), 'xxprogamerxx2026');
});

test('names without three usable letters use the tag', () => {
  assert.equal(slugBase('😎🔥', '#2U9CUY8VJ'), '2u9cuy8vj');
  assert.equal(slugBase('小明', '#ABC123'), 'abc123');
});

test('taken names get a number, and only plain slugs pass', () => {
  assert.equal(slugCandidate('woody', 1), 'woody');
  assert.equal(slugCandidate('woody', 3), 'woody3');
  assert.equal(isSlug('woody2'), true);
  assert.equal(isSlug('Woody'), false);
  assert.equal(isSlug('a/b'), false);
});
