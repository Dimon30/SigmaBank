import test from 'node:test';
import assert from 'node:assert/strict';
import { validateDraft, stepOf } from '../../frontend/client-web/src/components/application/draftValidation.ts';

const product = { minAmount: 300000, maxAmount: 10000000, minTermMonths: 3, maxTermMonths: 36,
  purposes: [{ code: 'WORKING_CAPITAL' }], collateral: 'NONE', guaranteeRequired: false };
const complete = () => ({ productCode: 'EXPRESS', amount: 300000, termMonths: 3, purpose: 'WORKING_CAPITAL', purposeDescription: '',
  form: { finance: { annualRevenue: 12000000, monthlyLoanPayments: 0 }, confirmations: { dataAccurate: true } }, bkiConsent: true });
const fields = (draft, selected = product) => validateDraft(draft, selected).map(problem => problem.field);

test('all mandatory fields are assigned to the step that must block forward navigation', () => {
  const draft = { ...complete(), amount: null, termMonths: null, purpose: null, form: {}, bkiConsent: false };
  assert.deepEqual(fields(draft), ['amount', 'termMonths', 'purpose', 'form.finance.annualRevenue', 'form.finance.monthlyLoanPayments', 'bkiConsent', 'form.confirmations.dataAccurate']);
  assert.deepEqual(fields(draft).map(stepOf), [0, 0, 0, 1, 1, 3, 3]);
  assert.ok(validateDraft(complete(), undefined).some(problem => problem.field === 'productCode'));
});

test('inclusive product limits, zero payments and a business loss are accepted', () => {
  assert.deepEqual(fields(complete()), []);
  const draft = complete();
  draft.amount = 10000000; draft.termMonths = 36; draft.form.finance.netProfit = -500000;
  assert.deepEqual(fields(draft), []);
  draft.amount++; draft.termMonths++; draft.purpose = 'EQUIPMENT';
  assert.deepEqual(fields(draft), ['amount', 'termMonths', 'purpose']);
});

test('missing, negative and non-finite finance values cannot pass the finance step', () => {
  for (const value of [null, 0, -1, Infinity, NaN]) {
    const draft = complete(); draft.form.finance.annualRevenue = value;
    assert.ok(fields(draft).includes('form.finance.annualRevenue'));
  }
  for (const value of [null, -1, Infinity, NaN]) {
    const draft = complete(); draft.form.finance.monthlyLoanPayments = value;
    assert.ok(fields(draft).includes('form.finance.monthlyLoanPayments'));
  }
  const draft = complete(); draft.form.finance.employees = 1.5; draft.form.finance.netProfit = NaN;
  assert.deepEqual(fields(draft), ['form.finance.netProfit', 'form.finance.employees']);
});

test('required security, optional partially entered security and guarantees are validated', () => {
  const draft = complete();
  assert.deepEqual(fields(draft, { ...product, collateral: 'REQUIRED', guaranteeRequired: true }), ['form.collateral.type', 'form.collateral.value', 'form.guarantee.ownerGuarantee']);
  assert.deepEqual(fields(draft, { ...product, collateral: 'OPTIONAL' }), []);
  draft.form.collateral = { type: 'EQUIPMENT', value: null };
  assert.deepEqual(fields(draft, { ...product, collateral: 'OPTIONAL' }), ['form.collateral.value']);
  draft.form.collateral.value = 500000;
  assert.deepEqual(fields(draft, { ...product, collateral: 'OPTIONAL' }), []);
});
