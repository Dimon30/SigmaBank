import type { components } from './schema';

type S = components['schemas'];

/** Данные мастера заявки (поле form): структура согласована с проверкой полноты на сервере. */
export interface ApplicationForm {
  finance?: {
    annualRevenue?: number | null;
    netProfit?: number | null;
    monthlyLoanPayments?: number | null;
    employees?: number | null;
  };
  collateral?: {
    type?: 'EQUIPMENT' | 'VEHICLE' | 'REAL_ESTATE' | null;
    description?: string | null;
    value?: number | null;
  };
  guarantee?: { ownerGuarantee?: boolean | null };
  confirmations?: { dataAccurate?: boolean | null };
}

export type ApplicationView = Omit<S['ApplicationView'], 'form'> & { form: ApplicationForm };
export type ApplicationSummary = S['ApplicationSummary'];
export type ApplicationStatus = S['ApplicationView']['status'];
export type ProgressStep = S['ProgressStep'];
export type TimelineItem = S['TimelineItem'];
export type CompanyView = S['CompanyView'];
export type ProductView = S['ProductView'];
export type PurposeView = S['PurposeView'];
export type PurposeCode = S['PurposeView']['code'];
export type Recommendation = S['Recommendation'];
export type RecommendationResponse = S['RecommendationResponse'];
export type UserView = S['UserView'];
export type TokenResponse = S['TokenResponse'];
export type DemoAccount = S['DemoAccount'];
export type Role = S['UserView']['role'];

export interface FieldProblem {
  field: string;
  message: string;
}

export type ContractView = S['ContractView'];
export type OfferView = S['OfferView'];
export type FeedCard = S['FeedCard'];
export type FeedResponse = S['FeedResponse'];
export type QueueItem = S['QueueItem'];
export type QueueResponse = S['QueueResponse'];
export type QueueGroup = S['QueueItem']['group'];
export type Dossier = Omit<S['Dossier'], 'application'> & {
  application: Omit<S['DossierApplication'], 'form'> & { form: ApplicationForm };
};
export type Factor = S['Factor'];
export type ScheduleRow = S['ScheduleRow'];
export type DocumentView = S['DocumentView'];
export type DocumentCheck = S['DocumentCheck'];
export type DemoDocument = S['DemoDocument'];
export type RegistrationRequest = S['RegistrationRequest'];
export type RegistrationCompany = S['RegistrationCompany'];
export type DashboardData = S['Dashboard'];
export type ParsedTask = S['ParsedTask'];
export type Explanation = S['Explanation'];
export type DossierSummary = S['DossierSummary'];
