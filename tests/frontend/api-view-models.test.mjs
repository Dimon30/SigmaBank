import test from 'node:test';
import assert from 'node:assert/strict';
import { apiPayload } from '../../frontend/shared/src/api/viewModels.ts';

test('application transport sections produce the complete screen model without changing the response', () => {
  const response = {
    details: { identity: { id: 'a', number: 'N1', status: 'APPROVED', statusTitle: 'Одобрена' },
      form: { amount: 100, termMonths: 12, form: { finance: { annualRevenue: 500 } }, bkiConsent: true },
      lifecycle: { stage: { code: 'DECISION' }, progress: [], canEdit: false, canCancel: false, version: 3 } },
    terms: { product: { code: 'EXPRESS' }, purpose: null, requiredDocuments: ['ОФР'], estimate: null },
    credit: { review: { decision: { message: 'Одобрено' }, infoRequest: null }, offer: { id: 4 }, contract: null },
    documents: [{ id: 'd' }], timeline: [{ id: 7 }],
  };
  const saved = structuredClone(response);
  assert.deepEqual(apiPayload(response), { id: 'a', number: 'N1', status: 'APPROVED', statusTitle: 'Одобрена',
    amount: 100, termMonths: 12, form: { finance: { annualRevenue: 500 } }, bkiConsent: true,
    stage: { code: 'DECISION' }, progress: [], canEdit: false, canCancel: false, version: 3,
    product: { code: 'EXPRESS' }, purpose: null, requiredDocuments: ['ОФР'], estimate: null,
    decision: { message: 'Одобрено' }, infoRequest: null, offer: { id: 4 }, contract: null,
    documents: [{ id: 'd' }], timeline: [{ id: 7 }] });
  assert.deepEqual(response, saved);
});

test('bank model retains all source, assessment, employee-action and contract data', () => {
  const response = { context: { application: { details: { id: 'a', form: {} }, actions: { canDecide: true } },
    company: { inn: '0199100220' }, documents: [] },
    sourcesSection: { taxpayer: { arrears: 0 }, statements: null, creditReport: null, turnover: { months: 12 }, states: [{ status: 'OK' }] },
    credit: { assessment: { decisions: [{ id: 9 }], recommendedOffer: { amount: 120 }, offer: null, infoRequest: null },
      scoring: { score: 700 }, contract: { number: 'C1' } }, timeline: [{ id: 3 }] };
  assert.deepEqual(apiPayload(response), { application: { id: 'a', form: {} }, actions: { canDecide: true },
    company: { inn: '0199100220' }, documents: [], taxpayer: { arrears: 0 }, statements: null,
    creditReport: null, turnover: { months: 12 }, sources: [{ status: 'OK' }],
    decisions: [{ id: 9 }], recommendedOffer: { amount: 120 }, offer: null, infoRequest: null,
    scoring: { score: 700 }, contract: { number: 'C1' }, timeline: [{ id: 3 }] });
});

test('other endpoint contracts pass through unchanged', () => {
  for (const value of [{ accessToken: 'token' }, [{ id: 'summary' }], { code: 'BAD_REQUEST', details: [] }, null]) {
    assert.equal(apiPayload(value), value);
  }
});
