import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { trackProductEvent } from '../analytics';
import {
  requestId,
  ApiError,
  Card,
  ErrorPlate,
  Fact,
  formatDateTime,
  formatMoney,
  formatMonths,
  fieldProblems,
  useAuth,
  Loading,
  Page,
  StatusBadge,
  type ApplicationView,
  type DocumentView,
  type FieldProblem,
} from '@smartcredit/shared';
import { useApplication, useCancel, useCompany, useCreditInputOptions, useProducts, usePurposes, useSubmit } from '../api';
import { useDraftAutosave } from '../hooks/useDraftAutosave';
import { ContractCard, SignCard } from '../components/Contract';
import { DocumentList } from '../components/Documents';
import { InfoRequestCard, OfferCard, RejectionCard } from '../components/Decision';
import { Timeline } from '../components/Progress';
import { ApplicationStage } from '../components/ApplicationStage';
import { ApplicationOrder } from '../components/application/ApplicationOrder';
import { DraftTermsStep } from '../components/application/DraftTermsStep';
import { DraftFinanceStep } from '../components/application/DraftFinanceStep';
import { DraftCollateralStep } from '../components/application/DraftCollateralStep';
import { selectableTerms } from '../components/credit/termOptions';
import { DraftSaveError } from '../components/application/DraftSaveError';
import { DraftReviewStep } from '../components/application/DraftReviewStep';
import { DraftAssistant } from '../assistant/DraftAssistant';

export function ApplicationPage() {
  const { id = '' } = useParams();
  const { data: app, isLoading, error, refetch } = useApplication(id);
  if (isLoading) return <Page title='Заявка'><Loading /></Page>;
  const inaccessible = error instanceof ApiError && [401, 403, 404].includes(error.status);
  if (inaccessible || !app) return <Page title='Заявка'><ErrorPlate error={error} /></Page>;
  return <>
    {error && <div className='sc-stack'>
      <ErrorPlate error={error} title='Не удалось обновить заявку' />
      <div><Button view='secondary' size={40} onClick={() => void refetch()}>Обновить заявку</Button></div>
    </div>}
    {app.status === 'DRAFT' ? <DraftWizard key={app.id} app={app} /> : <StatusView app={app} />}
  </>;
}

// ------------------------------------------------------------------ мастер черновика

const STEPS = ['Условия', 'Финансы', 'Обеспечение', 'Проверка и отправка'];

function stepOf(field: string): number {
  if (field.startsWith('form.finance')) return 1;
  if (field.startsWith('form.collateral') || field.startsWith('form.guarantee')) return 2;
  if (field === 'bkiConsent' || field.startsWith('form.confirmations')) return 3;
  return 0;
}

function draftSubtitle(state: string): string {
  if (state === 'saving') return 'Сохраняем…';
  if (state === 'saved') return `Черновик сохранён · ${formatDateTime(new Date().toISOString())}`;
  return 'Черновик — изменения сохраняются автоматически';
}

function visibleSubmissionError(error: Error | null): Error | null {
  if (error instanceof ApiError && error.code === 'INCOMPLETE_APPLICATION') return null;
  return error;
}

type DraftProduct = NonNullable<ReturnType<typeof useProducts>['data']>[number];

function draftTermsPresentation(products: ReturnType<typeof useProducts>['data'], purposes: ReturnType<typeof usePurposes>['data'], product: DraftProduct | undefined, fallbackTerms: number[], selectedTerm: number | null) {
  return {
    productOptions: (products ?? []).map((p) => ({ key: p.code, content: `${p.name} — от ${p.rateFrom}%` })),
    purposeOptions: (purposes ?? []).map((p) => ({ key: p.code, content: p.title })),
    termOptions: selectableTerms(product?.termOptions ?? fallbackTerms, selectedTerm).map((t) => ({ key: String(t), content: formatMonths(t) })),
    amountHint: product ? `От ${formatMoney(product.minAmount)} до ${formatMoney(product.maxAmount)}` : undefined,
    productTerms: product ? `${product.collateralTitle}. ${product.guaranteeRequired ? 'Нужно поручительство собственника. ' : ''}${product.repaymentTitle}.` : undefined,
  };
}

function draftCollateralPresentation(product: DraftProduct | undefined) {
  const needsCollateral = product?.collateral === 'REQUIRED' || product?.collateral === 'OPTIONAL';
  return {
    showNoSecurity: !needsCollateral && !product?.guaranteeRequired,
    showCollateral: needsCollateral,
    showGuarantee: product?.guaranteeRequired ?? false,
    collateralDescription: product?.collateral === 'REQUIRED' ? 'Для этого продукта нужен залог — обычно это приобретаемое имущество.' : 'Залог не обязателен, но снижает ставку.',
  };
}

function DraftWizard({ app }: { app: ApplicationView }) {
  const { token } = useAuth();
  const navigate = useNavigate();
  const products = useProducts();
  const inputOptions = useCreditInputOptions();
  const purposes = usePurposes();
  const company = useCompany();
  const submit = useSubmit(app.id);
  const [showAssistant, setShowAssistant] = useState(false);
  const [applied, setApplied] = useState(false);
  const cancel = useCancel(app.id);

  const [step, setStep] = useState(0);
  useEffect(() => { trackProductEvent(token, 'DRAFT_OPENED', app.id); }, [token, app.id]);
  useEffect(() => { trackProductEvent(token, 'FORM_STEP_VIEWED', app.id, ['terms', 'finance', 'collateral', 'review'][step]); }, [token, app.id, step]);
  const [problems, setProblems] = useState<FieldProblem[]>([]);
  const { draft, saveState, saveError, conflict, retry, change, setForm, flush, discardPending, currentVersion } = useDraftAutosave(app, (touched) => {
    setProblems((ps) => ps.filter((p) => !touched.some((f) => p.field === f || p.field.startsWith(`${f}.`))));
  });

  const product = useMemo(() => products.data?.find((p) => p.code === draft.productCode), [products.data, draft.productCode]);
  const problemFor = (field: string) => problems.find((p) => p.field === field)?.message;

  /** Цифры из распознанного документа — в поля «Финансы». */
  const applyDocument = (doc: DocumentView) => {
    const revenue = doc.annualizedRevenue ?? doc.revenue;
    if (revenue == null) return;
    setForm({ finance: { annualRevenue: revenue, ...(doc.netProfit != null ? { netProfit: doc.netProfit } : {}) } });
  };
  /** После загрузки заполняем выручку сами, если клиент её ещё не указал. */
  const autofill = (doc: DocumentView) => {
    if (doc.usedAsEvidence && draft.form.finance?.annualRevenue == null) applyDocument(doc);
  };

  const seenDocuments = useRef(new Set(app.documents.filter(d => d.status === 'RECOGNIZED').map(d => d.id)));
  useEffect(() => {
    const fresh = app.documents.filter(d => d.status === 'RECOGNIZED' && !seenDocuments.current.has(d.id));
    fresh.forEach(d => seenDocuments.current.add(d.id));
    const doc = fresh.find(d => d.usedAsEvidence);
    if (doc && draft.form.finance?.annualRevenue == null) {
      const revenue = doc.annualizedRevenue ?? doc.revenue;
      if (revenue != null) setForm({ finance: { annualRevenue: revenue, ...(doc.netProfit != null ? { netProfit: doc.netProfit } : {}) } });
    }
  }, [app.documents, draft.form.finance?.annualRevenue, setForm]);

  const send = async () => {
    if (!await flush()) return;
    try {
      await submit.mutateAsync({ idempotencyKey: requestId(), version: currentVersion() });
    } catch (e) {
      const details = e instanceof ApiError ? fieldProblems(e.details) : [];
      if (e instanceof ApiError && e.code === 'INCOMPLETE_APPLICATION' && details.length > 0) {
        trackProductEvent(token, 'FORM_VALIDATION_FAILED', app.id);
        setProblems(details);
        setStep(Math.min(...details.map((p) => stepOf(p.field))));
      }
    }
  };

  const f = draft.form;
  const termsPresentation = draftTermsPresentation(products.data, purposes.data, product, inputOptions.data?.termOptions ?? [], draft.termMonths);
  const collateralPresentation = draftCollateralPresentation(product);
  const submitError = visibleSubmissionError(submit.error);

  return (
    <Page
      title={`Заявка ${app.number}`}
      subtitle={draftSubtitle(saveState)}
      actions={<StatusBadge status={app.status} title={app.stage.title} />}
    >
      {app.canUseAssistant && showAssistant ? <DraftAssistant id={app.id} version={app.version}
        savePending={async () => await flush() ? currentVersion() : null}
        onClose={() => setShowAssistant(false)} onApplied={() => { setShowAssistant(false); setApplied(true); }} /> :
      <div className='sc-stack'>
        <ApplicationOrder app={app} requestedAmount={draft.amount} saveBeforeLeaving={flush} />
        {app.canUseAssistant && <div className='sc-row'>
          <Button view='secondary' onClick={async () => {
            if (await flush()) { setApplied(false); setShowAssistant(true); }
          }}>ИИ-помощник по заявке</Button>
          {applied && <span role='status'>Изменения сохранены в вашей заявке</span>}
        </div>}
        <div className='sc-wizard'>
        <ol className='sc-wizard__steps'>
          {STEPS.map((title, i) => (
            <li key={title}>
              <button
                type='button'
                className={`sc-wizard__step ${i === step ? 'sc-wizard__step--active' : ''} ${
                  problems.some((p) => stepOf(p.field) === i) ? 'sc-wizard__step--error' : ''
                }`}
                onClick={() => setStep(i)}
              >
                <span className='sc-wizard__num'>{i + 1}</span>
                {title}
              </button>
            </li>
          ))}
        </ol>

        <div className='sc-stack' key={step}>
          <DraftSaveError message={saveError} conflict={conflict} saving={saveState === 'saving'} retry={retry} />

          {step === 0 && (
            <DraftTermsStep
              draft={draft}
              {...termsPresentation}
              estimate={app.estimate}
              problemFor={problemFor}
              onProductChange={(productCode) => change({ productCode }, { productCode })}
              onPurposeChange={(purpose) => change({ purpose }, { purpose })}
              onAmountChange={(amount) => change({ amount }, amount == null ? { clearAmount: true } : { amount, clearAmount: false })}
              onTermChange={(termMonths) => change({ termMonths }, { termMonths })}
              onDescriptionChange={(purposeDescription) => change({ purposeDescription }, { purposeDescription })}
            />
          )}

          {step === 1 && (
            <DraftFinanceStep
              app={app}
              finance={f.finance}
              problemFor={problemFor}
              onFinanceChange={(finance) => setForm({ finance })}
              onDocumentUploaded={autofill}
              onDocumentApply={applyDocument}
            />
          )}

          {step === 2 && (
            <DraftCollateralStep
              productName={product?.name}
              {...collateralPresentation}
              collateral={f.collateral}
              ownerGuarantee={f.guarantee?.ownerGuarantee ?? false}
              problemFor={problemFor}
              onCollateralChange={(collateral) => setForm({ collateral })}
              onGuaranteeChange={(checked) => setForm({ guarantee: { ownerGuarantee: checked } })}
            />
          )}

          {step === 3 && (
            <DraftReviewStep
              draft={draft}
              company={company.data}
              productName={product?.name}
              requiredDocuments={app.requiredDocuments}
              problemFor={problemFor}
              onBkiConsentChange={(checked) => change({ bkiConsent: checked }, { bkiConsent: checked })}
              onDataAccuracyChange={(checked) => setForm({ confirmations: { dataAccurate: checked } })}
            />
          )}

          {problems.length > 0 && (
            <Plate view='attention' title='Чтобы отправить заявку, заполните поля'>
              <ul className='sc-problems'>
                {problems.map((p) => (
                  <li key={p.field}>
                    <button type='button' className='sc-link-button' onClick={() => setStep(stepOf(p.field))}>
                      {p.message}
                    </button>
                  </li>
                ))}
              </ul>
            </Plate>
          )}
          {submitError && (
            <ErrorPlate error={submitError} title='Не удалось отправить' />
          )}

          <DraftNavigation
            step={step}
            saving={saveState === 'saving'}
            submitting={submit.isPending}
            cancelling={cancel.isPending}
            onPrevious={() => setStep(step - 1)}
            onNext={async () => { if (await flush()) setStep(step + 1); }}
            onSubmit={() => void send()}
            onDelete={() => {
              if (window.confirm('Удалить черновик заявки?')) cancel.mutate(undefined, { onSuccess: () => {
                discardPending();
                navigate('/applications');
              } });
            }}
          />
        </div>
      </div>
      </div>}
    </Page>
  );
}

// ------------------------------------------------------------------ заявка после отправки

function StatusView({ app }: { app: ApplicationView }) {
  const cancel = useCancel(app.id);
  return (
    <Page title={`Заявка ${app.number}`} subtitle={app.product?.name} actions={<StatusBadge status={app.status} title={app.stage.title} />}>
      <div className='sc-stack'>
        <ApplicationStage app={app} />
        <ApplicationOrder app={app} />
        <InfoRequestCard app={app} />
        {app.status !== 'INFO_REQUESTED' && app.documents.length > 0 && (
          <Card title='Документы'>
            <DocumentList app={app} />
          </Card>
        )}
        <SignCard app={app} />
        <ContractCard app={app} />
        {app.status !== 'ISSUED' && app.status !== 'SIGNED' && <OfferCard app={app} />}
        <RejectionCard app={app} />

        <div className='sc-grid sc-grid--2'>
          <Card title='Условия заявки'>
            <div className='sc-facts'>
              <Fact label='Продукт'>{app.product?.name}</Fact>
              <Fact label='Сумма'>{formatMoney(app.amount)}</Fact>
              <Fact label='Срок'>{formatMonths(app.termMonths)}</Fact>
              <Fact label='Цель'>{app.purpose?.title}</Fact>
              {app.estimate && <Fact label='Платёж (предварительно)'>{formatMoney(app.estimate.monthlyPayment)} в месяц</Fact>}
              <Fact label='Отправлена'>{formatDateTime(app.submittedAt)}</Fact>
            </div>
            {app.canCancel && (
              <div className='sc-row'>
                <Button
                  view='secondary'
                  size={40}
                  loading={cancel.isPending}
                  onClick={() => {
                    if (window.confirm('Отозвать заявку? Её рассмотрение прекратится.')) cancel.mutate();
                  }}
                >
                  Отозвать заявку
                </Button>
              </div>
            )}
            {cancel.error && <ErrorPlate error={cancel.error} />}
          </Card>
          <Card title='История'>
            <Timeline items={app.timeline} />
          </Card>
        </div>
      </div>
    </Page>
  );
}

function DraftNavigation({ step, saving, submitting, cancelling, onPrevious, onNext, onSubmit, onDelete }: {
  step: number;
  saving: boolean;
  submitting: boolean;
  cancelling: boolean;
  onPrevious: () => void;
  onNext: () => Promise<void>;
  onSubmit: () => void;
  onDelete: () => void;
}) {
  return (
    <div className='sc-row sc-wizard__nav'>
      {step > 0 && (
        <Button view='secondary' onClick={onPrevious}>
          Назад
        </Button>
      )}
      {step < STEPS.length - 1 ? (
        <Button view='accent' loading={saving} onClick={onNext}>
          Далее
        </Button>
      ) : (
        <Button view='accent' loading={submitting || saving} onClick={onSubmit}>
          Отправить заявку
        </Button>
      )}
      <span className='sc-spacer' />
      <Button
        view='text'
        loading={cancelling}
        onClick={onDelete}
      >
        Удалить черновик
      </Button>
    </div>
  );
}
