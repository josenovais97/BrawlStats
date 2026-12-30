import assert from 'node:assert/strict';
import test from 'node:test';

import { appNames } from '@/lib/bubble-app-l10n';

test('English names: capitals are cased, cased names are kept', async () => {
  const name = await appNames('en');
  assert.equal(name('EL PRIMO'), 'El Primo');
  assert.equal(name('8-BIT'), '8-Bit');
  assert.equal(name('Ring of Fire'), 'Ring of Fire');
  assert.equal(name('Out in the Open'), 'Out in the Open');
  assert.equal(name("Belle's Rock"), "Belle's Rock");
});
