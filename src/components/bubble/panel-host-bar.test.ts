import assert from 'node:assert/strict';
import { test } from 'node:test';

import { readHostBar } from './panel-host-bar';

test('only an app that asks for it gets the bar', () => {
  assert.equal(readHostBar('#v=68&s=play&hd=1&th=gold'), true);
  assert.equal(readHostBar('#v=66&s=play&th=gold'), false);
  assert.equal(readHostBar(''), false);
});
