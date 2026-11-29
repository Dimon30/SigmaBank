import type { ApplicationForm, JsonNode } from '@smartcredit/shared';
import type { DraftPatch } from '../api';

const record = (value: unknown): value is Record<string, unknown> =>
  value !== null && typeof value === 'object' && !Array.isArray(value);

/** Restore only fields that the draft API accepts, including explicitly cleared numbers. */
export function draftRecovery(value: unknown): { version: number; patch: DraftPatch } | null {
  if (!record(value) || !Number.isSafeInteger(value['version']) || (value['version'] as number) < 0 || !record(value['patch'])) return null;
  const raw = value['patch'];
  const patch: DraftPatch = {};
  for (const key of ['productCode', 'purposeDescription'] as const) {
    if (typeof raw[key] === 'string' && raw[key].length <= 2000) patch[key] = raw[key];
  }
  if (['WORKING_CAPITAL', 'EQUIPMENT', 'EXPANSION', 'CASH_GAP', 'CONTRACT', 'OTHER'].includes(String(raw['purpose']))) patch.purpose = raw['purpose'] as NonNullable<DraftPatch['purpose']>;
  for (const key of ['amount', 'termMonths'] as const) {
    if (typeof raw[key] === 'number' && Number.isFinite(raw[key])) patch[key] = raw[key];
  }
  for (const key of ['clearAmount', 'bkiConsent'] as const) {
    if (typeof raw[key] === 'boolean') patch[key] = raw[key];
  }
  if (record(raw['form'])) {
    const form: ApplicationForm = {};
    const sections = {
      finance: { annualRevenue: 'number', netProfit: 'number', monthlyLoanPayments: 'number', employees: 'number' },
      collateral: { type: 'string', description: 'string', value: 'number' },
      guarantee: { ownerGuarantee: 'boolean' }, confirmations: { dataAccurate: 'boolean' },
    };
    for (const [section, fields] of Object.entries(sections)) {
      const source = raw['form'][section];
      if (!record(source)) continue;
      const restored: Record<string, JsonNode> = {};
      for (const [field, type] of Object.entries(fields)) {
        const item = source[field];
        if (item === null || (typeof item === type && (typeof item !== 'number' || Number.isFinite(item)))) {
          restored[field] = item as JsonNode;
        }
      }
      if (Object.keys(restored).length) form[section] = restored;
    }
    if (Object.keys(form).length) patch.form = form;
  }
  return Object.keys(patch).length ? { version: value['version'] as number, patch } : null;
}
