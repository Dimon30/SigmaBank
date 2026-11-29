import type { components } from './schema';

type S = components['schemas'];

export type InPersonDraftRequest = S['InPersonDraftRequest'];
export type InPersonDraftView = S['InPersonDraftView'];
export type CompanyAuthorityCase = S['CompanyAuthorityCase'];

/** Данные мастера заявки (поле form): структура согласована с проверкой полноты на сервере. */
export type JsonNode = S['JsonNode'];
export type RawApplicationView = S['ApplicationView'];
export type RawDossierResponse = S['Dossier'];
export interface ApplicationForm extends Record<string, JsonNode> {
  finance?: {
    annualRevenue?: number | null;
    netProfit?: number | null;
    monthlyLoanPayments?: number | null;
    employees?: number | null;
  } | undefined;
  collateral?: {
    type?: 'EQUIPMENT' | 'VEHICLE' | 'REAL_ESTATE' | null;
    description?: string | null;
    value?: number | null;
  } | undefined;
  guarantee?: { ownerGuarantee?: boolean | null | undefined } | undefined;
  confirmations?: { dataAccurate?: boolean | null | undefined } | undefined;
}

export type ApplicationView = S['ApplicationIdentity'] & Omit<S['ApplicationFormView'], 'form'> &
  S['ApplicationLifecycle'] & Omit<S['ApplicationTermsView'], 'requestedProduct'> & S['ApplicationReview'] &
  Pick<S['ApplicationCredit'], 'offer' | 'contract'> & Pick<S['ApplicationView'], 'documents' | 'timeline'> & { form: ApplicationForm };
export type ApplicationSummary = S['ApplicationSummary'];
export type ApplicationStatus = S['ApplicationIdentity']['status'];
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
export type Dossier = Omit<S['DossierAssessmentView'], never> & Pick<S['DossierCredit'], 'scoring' | 'contract'> & {
  application: Omit<S['DossierApplication'], 'form'> & { form: ApplicationForm };
  company: S['CompanyView']; documents: S['DocumentView'][]; actions: S['DossierActions'];
  taxpayer: S['TaxpayerData'] | null; statements: S['StatementsData'] | null;
  creditReport: S['BkiReportData'] | null; turnover: S['TurnoverData'] | null;
  sources: S['SourceView'][]; timeline: S['BankTimelineItem'][];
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

export type CompanyProfileUpdate = components['schemas']['CompanyProfileUpdate'];
