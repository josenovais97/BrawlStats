import assert from 'node:assert/strict';
import { test } from 'node:test';

import { ALL_TABS, editorOrder, moveTab, readShown, toggleTab } from './panel-tabs';

test('stored tab list: cleaned, never empty', () => {
  assert.deepEqual(readShown(null), [...ALL_TABS]);
  assert.deepEqual(readShown('nonsense'), [...ALL_TABS]);
  assert.deepEqual(readShown('[]'), [...ALL_TABS]);
  assert.deepEqual(readShown('["meta","meta","bogus","draft"]'), ['meta', 'draft']);
});

test('hiding keeps one tab; showing again puts it last', () => {
  assert.deepEqual(toggleTab(['meta'], 'meta'), ['meta']);
  assert.deepEqual(toggleTab(['meta', 'draft'], 'meta'), ['draft']);
  assert.deepEqual(toggleTab(['draft'], 'meta'), ['draft', 'meta']);
});

test('moving stays inside the list', () => {
  assert.deepEqual(moveTab(['meta', 'draft', 'comps'], 'draft', -1), ['draft', 'meta', 'comps']);
  assert.deepEqual(moveTab(['meta', 'draft'], 'meta', -1), ['meta', 'draft']);
  assert.deepEqual(moveTab(['meta', 'draft'], 'draft', 1), ['meta', 'draft']);
  assert.deepEqual(editorOrder(['builds', 'meta']), ['builds', 'meta', 'comps', 'draft', 'counters', 'trophies']);
});
