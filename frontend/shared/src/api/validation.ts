import type { FieldProblem } from './types';
import type { DocumentView } from './types';

export const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);
export const isFiniteNumber = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value);
export const isNullableString = (value: unknown): value is string | null => value === null || typeof value === 'string';

export function isDocumentView(value: unknown): value is DocumentView {
  return isRecord(value)
    && typeof value['id'] === 'string' && value['id'].length > 0
    && typeof value['fileName'] === 'string'
    && typeof value['contentType'] === 'string'
    && isFiniteNumber(value['sizeBytes']) && Number.isSafeInteger(value['sizeBytes']) && value['sizeBytes'] >= 0
    && typeof value['uploadedAt'] === 'string' && Number.isFinite(Date.parse(value['uploadedAt']))
    && ['UPLOADED', 'PROCESSING', 'RECOGNIZED', 'UNRECOGNIZED', 'FAILED'].includes(String(value['status']))
    && typeof value['statusTitle'] === 'string'
    && isNullableString(value['method'])
    && (value['kind'] === null || value['kind'] === 'INCOME_STATEMENT' || value['kind'] === 'USN_DECLARATION')
    && isNullableString(value['kindTitle'])
    && isNullableString(value['inn'])
    && (value['year'] === null || (isFiniteNumber(value['year']) && Number.isSafeInteger(value['year'])))
    && (value['revenue'] === null || isFiniteNumber(value['revenue']))
    && isNullableString(value['revenueLine'])
    && (value['netProfit'] === null || isFiniteNumber(value['netProfit']))
    && (value['annualizedRevenue'] === null || isFiniteNumber(value['annualizedRevenue']))
    && Array.isArray(value['checks'])
    && value['checks'].every((item) => isRecord(item) && (item['ok'] === null || typeof item['ok'] === 'boolean') && typeof item['text'] === 'string')
    && typeof value['usedAsEvidence'] === 'boolean'
    && (value['recognitionMs'] === null || (isFiniteNumber(value['recognitionMs']) && Number.isSafeInteger(value['recognitionMs'])))
    && typeof value['canDelete'] === 'boolean';
}

export function fieldProblems(value: unknown): FieldProblem[] {
  if (!Array.isArray(value)) return [];
  return value.filter((item): item is FieldProblem =>
    isRecord(item) && typeof item['field'] === 'string' && typeof item['message'] === 'string');
}

export function numericField(value: unknown, field: string): number | undefined {
  if (!isRecord(value)) return undefined;
  const result = value[field];
  return isFiniteNumber(result) ? result : undefined;
}

export function textField(value: unknown, field: string): string | undefined {
  if (!isRecord(value)) return undefined;
  const result = value[field];
  return typeof result === 'string' ? result : undefined;
}
