import type { components } from './schema';
import type { ApplicationForm, ApplicationView, Dossier } from './types';
import { invalidResponse } from './errors';
import { isFiniteNumber, isRecord } from './validation';

type S = components['schemas'];
type ApplicationResponse = {
  details: { identity: object; form: object; lifecycle: object };
  terms: object;
  credit: { review: object; offer: unknown; contract: unknown };
  documents: unknown[];
  timeline: unknown[];
};
type DossierResponse = {
  context: { application: { details: object; actions: object }; company: object; documents: unknown[] };
  sourcesSection: object;
  credit: { assessment: object; scoring: unknown; contract: unknown };
  timeline: unknown[];
};
export type ApiPayload<T> = T extends ApplicationResponse ? ApplicationView : T extends DossierResponse ? Dossier : T;

function hasKeys(value: Record<string, unknown>, keys: readonly string[]): boolean {
  return keys.every((key) => key in value);
}

const applicationResponse = (value: unknown): value is S['ApplicationView'] =>
  isRecord(value) && isRecord(value['details']) && isRecord(value['details']['identity'])
    && hasKeys(value['details']['identity'], ['id', 'number', 'status', 'statusTitle'])
    && isRecord(value['details']['form']) && hasKeys(value['details']['form'], ['amount', 'termMonths', 'purposeDescription', 'form', 'bkiConsent'])
    && isRecord(value['details']['lifecycle']) && hasKeys(value['details']['lifecycle'], ['stage', 'progress', 'canEdit', 'canCancel', 'version'])
    && isRecord(value['terms']) && hasKeys(value['terms'], ['product', 'purpose', 'requiredDocuments', 'estimate'])
    && isRecord(value['credit']) && isRecord(value['credit']['review'])
    && hasKeys(value['credit']['review'], ['decision', 'infoRequest'])
    && 'offer' in value['credit'] && 'contract' in value['credit']
    && Array.isArray(value['documents']) && Array.isArray(value['timeline']);
const dossierResponse = (value: unknown): value is S['Dossier'] => {
  if (!isRecord(value) || !isRecord(value['context']) || !isRecord(value['context']['application'])
    || !isRecord(value['context']['application']['details']) || !isRecord(value['context']['application']['actions'])
    || !hasKeys(value['context']['application']['details'], ['id', 'number', 'status', 'form', 'version'])
    || !hasKeys(value['context']['application']['actions'], ['canAssign', 'canDecide', 'canRequestInfo', 'decisionLimit'])
    || !isRecord(value['context']['company']) || !Array.isArray(value['context']['documents'])
    || !isRecord(value['sourcesSection']) || !hasKeys(value['sourcesSection'], ['taxpayer', 'statements', 'creditReport', 'turnover', 'states'])
    || !Array.isArray(value['sourcesSection']['states'])
    || !isRecord(value['credit']) || !isRecord(value['credit']['assessment'])
    || !hasKeys(value['credit']['assessment'], ['decisions', 'recommendedOffer', 'offer', 'infoRequest'])
    || !Array.isArray(value['timeline'])) return false;
  return true;
};

function isJsonValue(value: unknown): value is S['JsonNode'] {
  if (value === null || typeof value === 'string' || typeof value === 'boolean') return true;
  if (isFiniteNumber(value)) return true;
  if (Array.isArray(value)) return value.every(isJsonValue);
  return isRecord(value) && Object.values(value).every(isJsonValue);
}

function isJsonObject(value: unknown): value is Record<string, S['JsonNode']> {
  return isRecord(value) && Object.values(value).every(isJsonValue);
}

const optionalNumber = (value: unknown): boolean => value === undefined || value === null || isFiniteNumber(value);
const optionalString = (value: unknown): boolean => value === undefined || value === null || typeof value === 'string';
const optionalBoolean = (value: unknown): boolean => value === undefined || value === null || typeof value === 'boolean';

function isApplicationForm(value: unknown): value is ApplicationForm {
  if (!isJsonObject(value)) return false;
  const finance = value['finance'];
  const collateral = value['collateral'];
  const guarantee = value['guarantee'];
  const confirmations = value['confirmations'];
  return (finance === undefined || (isRecord(finance)
      && ['annualRevenue', 'netProfit', 'monthlyLoanPayments', 'employees'].every(key => optionalNumber(finance[key]))))
    && (collateral === undefined || (isRecord(collateral)
      && (collateral['type'] === undefined || collateral['type'] === null || ['EQUIPMENT', 'VEHICLE', 'REAL_ESTATE'].includes(String(collateral['type'])))
      && optionalString(collateral['description']) && optionalNumber(collateral['value'])))
    && (guarantee === undefined || (isRecord(guarantee) && optionalBoolean(guarantee['ownerGuarantee'])))
    && (confirmations === undefined || (isRecord(confirmations) && optionalBoolean(confirmations['dataAccurate'])));
}

function applicationForm(value: unknown): ApplicationForm {
  if (!isApplicationForm(value)) throw invalidResponse();
  return value;
}

/** Сетевые разделы преобразуются в модель экрана в одной границе API-клиента. */
export function applicationView(value: S['ApplicationView']): ApplicationView {
  return {
    ...value.details.identity,
    ...value.details.form,
    ...value.details.lifecycle,
    ...value.terms,
    ...value.credit.review,
    offer: value.credit.offer,
    contract: value.credit.contract,
    documents: value.documents,
    timeline: value.timeline,
    form: applicationForm(value.details.form.form),
  };
}

export function dossierView(value: S['Dossier']): Dossier {
  return {
    application: { ...value.context.application.details, form: applicationForm(value.context.application.details.form) },
    company: value.context.company,
    documents: value.context.documents,
    actions: value.context.application.actions,
    taxpayer: value.sourcesSection.taxpayer,
    statements: value.sourcesSection.statements,
    creditReport: value.sourcesSection.creditReport,
    turnover: value.sourcesSection.turnover,
    sources: value.sourcesSection.states,
    ...value.credit.assessment,
    scoring: value.credit.scoring,
    contract: value.credit.contract,
    timeline: value.timeline,
  };
}

export function apiPayload<T>(value: T): ApiPayload<T> {
  if (isRecord(value) && 'details' in value) {
    if (!applicationResponse(value)) throw invalidResponse();
    return applicationView(value) as ApiPayload<T>;
  }
  if (isRecord(value) && 'sourcesSection' in value) {
    if (!dossierResponse(value)) throw invalidResponse();
    return dossierView(value) as ApiPayload<T>;
  }
  return value as ApiPayload<T>;
}
