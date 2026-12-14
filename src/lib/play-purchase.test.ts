import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { test } from 'node:test';

import { readServiceKey, verdictFor } from './play-purchase';

test("Google's answer as a purchase state", () => {
  assert.equal(verdictFor(200, { purchaseState: 0 }), 'paid');
  assert.equal(verdictFor(200, { purchaseState: 0, purchaseType: 0 }), 'test');
  assert.equal(verdictFor(200, { purchaseState: 0, purchaseType: 1 }), 'promo');
  assert.equal(verdictFor(200, { purchaseState: 1 }), 'refunded');
  assert.equal(verdictFor(200, { purchaseState: 2 }), 'pending');
  // A token Google does not know: made up.
  assert.equal(verdictFor(400, null), 'refused');
  assert.equal(verdictFor(404, null), 'refused');
  assert.equal(verdictFor(410, null), 'refused');
  // Our setup or Google down: no answer, so nobody is turned away for it.
  assert.equal(verdictFor(401, null), null);
  assert.equal(verdictFor(403, null), null);
  assert.equal(verdictFor(500, null), null);
  assert.equal(verdictFor(200, null), null);
});

test('the service key, plain or base64, or none', () => {
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 1024 });
  const json = JSON.stringify({ client_email: 'x@y.iam.gserviceaccount.com', private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }) });
  assert.equal(readServiceKey(json)?.client_email, 'x@y.iam.gserviceaccount.com');
  assert.equal(readServiceKey(Buffer.from(json).toString('base64'))?.client_email, 'x@y.iam.gserviceaccount.com');
  assert.equal(readServiceKey(''), null);
  assert.equal(readServiceKey(undefined), null);
  assert.equal(readServiceKey('{"client_email": 1}'), null);
});
