import test from 'node:test';
import assert from 'node:assert/strict';
import { application, finalStatus } from '../load/contract.js';

test('load generator reads the deployed grouped application contract', () => {
  const response = { details: { identity: { id: 'id', status: 'DRAFT' }, form: {}, lifecycle: { version: 4 } } };
  assert.deepEqual(application(response), { id: 'id', status: 'DRAFT', version: 4 });
  for (const invalid of [null, {}, { id: 'legacy', version: 4 }, { ...response, details: { ...response.details, lifecycle: { version: '4' } } }]) {
    assert.equal(application(invalid), null);
  }
});

test('load waits for the final decision, including manual review and requests for information', () => {
  for (const status of ['APPROVED', 'COUNTER_OFFER', 'REJECTED', 'MANUAL_REVIEW', 'INFO_REQUESTED']) assert.equal(finalStatus(status), true);
  for (const status of ['DRAFT', 'SUBMITTED', 'CHECKING', 'ENRICHMENT', 'SCORING', null]) assert.equal(finalStatus(status), false);
});
