import test, { beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { FORM_DRAFT_TTL, formDraftKey, readFormDraft, writeFormDraft, clearFormDrafts, adoptGuestOrderDrafts, formFields } from '../../frontend/shared/src/forms/draftStorage.ts';
import { draftRecovery } from '../../frontend/client-web/src/hooks/draftRecovery.ts';

beforeEach(() => {
  const data = {};
  globalThis.sessionStorage = new Proxy({
    getItem: key => data[key] ?? null,
    setItem: (key, value) => { data[key] = String(value); },
    removeItem: key => { delete data[key]; },
  }, { ownKeys: () => Object.keys(data), getOwnPropertyDescriptor: () => ({ configurable: true, enumerable: true }) });
});

test('drafts survive reload reads, expire and discard corrupt or future-dated data', () => {
  const key = formDraftKey('client:alice', 'profile');
  writeFormDraft(key, { phone: '' });
  assert.deepEqual(readFormDraft(key), { phone: '' });
  for (const raw of ['broken', 'null', '[]', JSON.stringify({ version: 2, savedAt: Date.now(), data: {} }),
    JSON.stringify({ version: 1, savedAt: Date.now() - FORM_DRAFT_TTL, data: {} }),
    JSON.stringify({ version: 1, savedAt: Date.now() + 60_000, data: {} })]) {
    sessionStorage.setItem(key, raw);
    assert.equal(readFormDraft(key), null);
    assert.equal(sessionStorage.getItem(key), null);
  }
});

test('logout clears only its app and user; guest checkout follows login without replacing user edits', () => {
  const alice = 'client:alice', bob = 'client:bob', guest = 'client:guest';
  for (const scope of [alice, bob, 'bank:alice']) writeFormDraft(formDraftKey(scope, 'profile'), { name: scope });
  writeFormDraft(formDraftKey(guest, 'registration'), { lastName: 'Private' });
  writeFormDraft(formDraftKey(guest, 'order-cart:SHOP'), { CNC_BASE: 3 });
  writeFormDraft(formDraftKey(guest, 'order-calculation:1'), { ownFundsRub: null });
  writeFormDraft(formDraftKey(alice, 'order-cart:SHOP'), { CNC_BASE: 2 });
  adoptGuestOrderDrafts(guest, alice);
  assert.deepEqual(readFormDraft(formDraftKey(alice, 'order-cart:SHOP')), { CNC_BASE: 2 });
  assert.deepEqual(readFormDraft(formDraftKey(alice, 'order-calculation:1')), { ownFundsRub: null });
  assert.equal(readFormDraft(formDraftKey(alice, 'registration')), null);
  clearFormDrafts(alice);
  assert.equal(readFormDraft(formDraftKey(alice, 'profile')), null);
  assert.deepEqual(readFormDraft(formDraftKey(bob, 'profile')), { name: bob });
  assert.deepEqual(readFormDraft(formDraftKey('bank:alice', 'profile')), { name: 'bank:alice' });
});

test('field allowlist keeps explicit empty and zero inputs and rejects credentials and malformed values', () => {
  const defaults = { name: '', amount: null, term: 24, agree: false, password: '', passport: '', accessToken: '' };
  assert.deepEqual(formFields(defaults, { name: '', amount: 0, term: 0, agree: true,
    password: 'secret', passport: 'image', accessToken: 'secret', extra: 'drop' }, { amount: 'number' }),
  { name: '', amount: 0, term: 0, agree: true });
  assert.deepEqual(formFields(defaults, { amount: null }, { amount: 'number' }), { amount: null });
  assert.deepEqual(formFields(defaults, { amount: 'wrong', term: {}, name: [], agree: 'true' }, { amount: 'number' }), {});
  assert.deepEqual(formFields(defaults, { amount: Infinity, name: 'x'.repeat(10001) }, { amount: 'number' }), {});
});

test('storage denial or quota errors do not throw', () => {
  globalThis.sessionStorage = { getItem() { throw Error('denied'); }, setItem() { throw Error('quota'); }, removeItem() { throw Error('denied'); } };
  assert.equal(readFormDraft('key'), null);
  assert.equal(writeFormDraft('key', {}), false);
  assert.doesNotThrow(() => clearFormDrafts('scope'));
});

test('application recovery accepts only the patch contract including nulls and unsubmitted consents', () => {
  const patch = { clearAmount: true, purpose: 'CASH_GAP', purposeDescription: '', bkiConsent: false,
    form: { finance: { annualRevenue: 100, netProfit: null, monthlyLoanPayments: 0 },
      collateral: { type: 'EQUIPMENT', value: null }, confirmations: { dataAccurate: true } } };
  assert.deepEqual(draftRecovery({ version: 3, patch }), { version: 3, patch });
  assert.equal(draftRecovery({ version: 3, patch: { purpose: 'OTHER' } })?.patch.purpose, 'OTHER');
  assert.equal(draftRecovery({ version: '3', patch }), null);
  assert.equal(draftRecovery({ version: 3, patch: { password: 'secret', amount: 'wrong', form: { finance: { annualRevenue: 'wrong' } } } }), null);
});
