import type { components } from './schema';
import type { ApplicationForm, ApplicationView, Dossier } from './types';

type S = components['schemas'];
export type ApiPayload<T> = T extends S['ApplicationView'] ? ApplicationView : T extends S['Dossier'] ? Dossier : T;

const record = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null;
const applicationResponse = (value: unknown): value is S['ApplicationView'] =>
  record(value) && 'details' in value && 'terms' in value && 'credit' in value;
const dossierResponse = (value: unknown): value is S['Dossier'] =>
  record(value) && 'context' in value && 'sourcesSection' in value && 'credit' in value;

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
    form: value.details.form.form as ApplicationForm,
  };
}

export function dossierView(value: S['Dossier']): Dossier {
  return {
    application: { ...value.context.application.details, form: value.context.application.details.form as ApplicationForm },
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
  if (applicationResponse(value)) return applicationView(value) as ApiPayload<T>;
  if (dossierResponse(value)) return dossierView(value) as ApiPayload<T>;
  return value as ApiPayload<T>;
}
