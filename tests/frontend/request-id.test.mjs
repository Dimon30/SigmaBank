import assert from 'node:assert/strict';
import { test } from 'node:test';
import { requestId } from '../../frontend/shared/src/requestId.ts';

test('HTTP checkout uses random bytes to produce distinct v4 request IDs', (t) => {
  const getRandomValues = crypto.getRandomValues.bind(crypto);
  t.mock.getter(globalThis, 'crypto', () => ({ getRandomValues }));
  const ids = Array.from({ length: 4 }, requestId);
  assert.equal(new Set(ids).size, ids.length);
  for (const id of ids) assert.match(id, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
});
