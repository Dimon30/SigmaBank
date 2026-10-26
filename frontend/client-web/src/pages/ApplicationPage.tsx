import { Button } from '@alfalab/core-components-button';
import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { Plate } from '@alfalab/core-components-plate';
import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { trackProductEvent } from '../analytics';
import {
  ApiError,
  Card,
  COLLATERAL_TITLES,
  ErrorPlate,
  Fact,
  formatAge,
  formatDateTime,
  formatMoney,
  formatMonths,
  useAuth,
  Loading,
  Page,
  StatusBadge,
  type ApplicationForm,
  type ApplicationView,
  type DocumentView,
  type FieldProblem,
  type PurposeCode,
} from '@smartcredit/shared';
import { useApplication, useCancel, useCompany, useProducts, usePurposes, useSaveDraft, useSubmit, type DraftPatch } from '../api';
import { ContractCard, SignCard } from '../components/Contract';
import { DocumentList, DocumentUpload } from '../components/Documents';
import { InfoRequestCard, OfferCard, RejectionCard } from '../components/Decision';
import { MoneyField } from '../components/MoneyField';
import { Timeline } from '../components/Progress';
import { ApplicationStage } from '../components/ApplicationStage';

export function ApplicationPage() {
  const { id = '' } = useParams();
  const { data: app, isLoading, error } = useApplication(id);
  if (isLoading) return <Page title='Заявка'><Loading /></Page>;
  if (error || !app) return <Page title='Заявка'><ErrorPlate error={error} /></Page>;
  return app.status === 'DRAFT' ? <DraftWizard key={app.id} app={app} /> : <StatusView app={app} />;
}

// ------------------------------------------------------------------ мастер черновика

const STEPS = ['Условия', 'Финансы', 'Обеспечение', 'Проверка и отправка'];
const TERMS = [3, 6, 12, 18, 24, 36, 48, 60, 72, 84];
const COLLATERAL_TYPES = Object.entries(COLLATERAL_TITLES).map(([key, content]) => ({ key, content }));

interface LocalDraft {
  productCode: string | null;
  amount: number | null;
  termMonths: number | null;
  purpose: PurposeCode | null;
  purposeDescription: string;
  form: ApplicationForm;
  bkiConsent: boolean;
}

function stepOf(field: string): number {
  if (field.startsWith('form.finance')) return 1;
  if (field.startsWith('form.collateral') || field.startsWith('form.guarantee')) return 2;
  if (field === 'bkiConsent' || field.startsWith('form.confirmations')) return 3;
  return 0;
}

/** Пути изменённых полей (form.finance.annualRevenue и т. п.) — чтобы снимать ошибки только с них. */
function changedFields(patch: DraftPatch): string[] {
  const out: string[] = [];
  const walk = (prefix: string, value: unknown) => {
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      for (const [k, v] of Object.entries(value)) walk(`${prefix}.${k}`, v);
    } else {
      out.push(prefix);
    }
  };
  for (const [k, v] of Object.entries(patch)) {
    if (k === 'form') walk('form', v);
    else out.push(k);
  }
  return out;
}

/** Глубокое слияние частичных изменений формы для очереди автосохранения. */
function mergeForm(a: ApplicationForm = {}, b: ApplicationForm = {}): ApplicationForm {
  const out: Record<string, unknown> = { ...a };
  for (const [k, v] of Object.entries(b)) {
    const prev = out[k];
    out[k] = v && typeof v === 'object' && prev && typeof prev === 'object' ? { ...prev, ...v } : v;
  }
  return out as ApplicationForm;
}

function DraftWizard({ app }: { app: ApplicationView }) {
  const { token } = useAuth();
  const navigate = useNavigate();
  const products = useProducts();
  const purposes = usePurposes();
  const company = useCompany();
  const save = useSaveDraft(app.id);
  const submit = useSubmit(app.id);
  const cancel = useCancel(app.id);

  const [step, setStep] = useState(0);
  useEffect(() => { trackProductEvent(token, 'DRAFT_OPENED', app.id); }, [token, app.id]);
  useEffect(() => { trackProductEvent(token, 'FORM_STEP_VIEWED', app.id, ['terms', 'finance', 'collateral', 'review'][step]); }, [token, app.id, step]);
  const [draft, setDraft] = useState<LocalDraft>(() => ({
    productCode: app.product?.code ?? null,
    amount: app.amount,
    termMonths: app.termMonths,
    purpose: app.purpose?.code ?? null,
    purposeDescription: app.purposeDescription ?? '',
    form: app.form ?? {},
    bkiConsent: app.bkiConsent,
  }));
  const [saveState, setSaveState] = useState<'idle' | 'saving' | 'saved' | 'error'>('idle');
  const [saveError, setSaveError] = useState<string | null>(null);
  const [problems, setProblems] = useState<FieldProblem[]>([]);

  const version = useRef(app.version);
  const pending = useRef<DraftPatch>({});
  const timer = useRef<number | undefined>(undefined);
  const inflight = useRef<Promise<boolean> | null>(null);

  const product = useMemo(() => products.data?.find((p) => p.code === draft.productCode), [products.data, draft.productCode]);
  const problemFor = (field: string) => problems.find((p) => p.field === field)?.message;

  /** Отправка накопленных изменений: строго по одной, с версией из последнего ответа сервера. */
  const flush = async (): Promise<boolean> => {
    window.clearTimeout(timer.current);
    while (inflight.current) {
      if (!await inflight.current) return false;
    }
    const patch = pending.current;
    if (Object.keys(patch).length === 0) return true;
    pending.current = {};
    setSaveState('saving');
    const run = save
      .mutateAsync({ version: version.current, patch })
      .then((res) => {
        version.current = res.version;
        setSaveState('saved');
        setSaveError(null);
        return true;
      })
      .catch((e: unknown) => {
        pending.current = {
          ...patch,
          ...pending.current,
          ...(patch.form || pending.current.form ? { form: mergeForm(patch.form, pending.current.form) } : {}),
        };
        setSaveState('error');
        setSaveError(e instanceof ApiError ? e.message : 'Не удалось сохранить');
        return false;
      })
      .finally(() => {
        inflight.current = null;
      });
    inflight.current = run;
    return await run && await flush();
  };
  const flushRef = useRef(flush);
  flushRef.current = flush;

  useEffect(() => {
    if (app.version <= version.current || inflight.current || Object.keys(pending.current).length) return;
    version.current = app.version;
    setDraft({
      productCode: app.product?.code ?? null, amount: app.amount, termMonths: app.termMonths,
      purpose: app.purpose?.code ?? null, purposeDescription: app.purposeDescription ?? '',
      form: app.form ?? {}, bkiConsent: app.bkiConsent,
    });
  }, [app]);

  const change = (local: Partial<LocalDraft>, patch: DraftPatch) => {
    setDraft((d) => ({ ...d, ...local, form: local.form ? mergeForm(d.form, local.form) : d.form }));
    pending.current = {
      ...pending.current,
      ...patch,
      form: patch.form ? mergeForm(pending.current.form, patch.form) : pending.current.form,
    };
    if (!pending.current.form) delete pending.current.form;
    const touched = changedFields(patch);
    setProblems((ps) => ps.filter((p) => !touched.some((f) => p.field === f || p.field.startsWith(`${f}.`))));
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => void flush(), 700);
  };

  const setForm = (form: ApplicationForm) => change({ form }, { form });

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

  useEffect(() => {
    const persist = () => { void flushRef.current(); };
    window.addEventListener('pagehide', persist);
    return () => {
      window.removeEventListener('pagehide', persist);
      persist();
    };
  }, []);

  const send = async () => {
    if (!await flush()) return;
    try {
      await submit.mutateAsync(crypto.randomUUID());
    } catch (e) {
      if (e instanceof ApiError && e.code === 'INCOMPLETE_APPLICATION' && Array.isArray(e.details)) {
        trackProductEvent(token, 'FORM_VALIDATION_FAILED', app.id);
        const list = e.details as FieldProblem[];
        setProblems(list);
        setStep(Math.min(...list.map((p) => stepOf(p.field))));
      }
    }
  };

  const f = draft.form;
  const needsCollateral = product?.collateral === 'REQUIRED' || product?.collateral === 'OPTIONAL';

  return (
    <Page
      title={`Заявка ${app.number}`}
      subtitle={
        saveState === 'saving'
          ? 'Сохраняем…'
          : saveState === 'saved'
            ? `Черновик сохранён · ${formatDateTime(new Date().toISOString())}`
            : 'Черновик — изменения сохраняются автоматически'
      }
      actions={<StatusBadge status={app.status} title={app.stage.title} />}
    >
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
          {saveError && (
            <Plate view='negative' title='Черновик не сохранился'>
              {saveError}
            </Plate>
          )}

          {step === 0 && (
            <Card title='Условия кредита'>
              <div className='sc-grid sc-grid--2'>
                <Select
                  label='Продукт'
                  block
                  options={(products.data ?? []).map((p) => ({ key: p.code, content: `${p.name} — от ${p.rateFrom}%` }))}
                  selected={draft.productCode ?? undefined}
                  error={problemFor('productCode')}
                  onChange={({ selected }) => selected && change({ productCode: selected.key }, { productCode: selected.key })}
                />
                <Select
                  label='Цель'
                  block
                  options={(purposes.data ?? []).map((p) => ({ key: p.code, content: p.title }))}
                  selected={draft.purpose ?? undefined}
                  error={problemFor('purpose')}
                  onChange={({ selected }) =>
                    selected && change({ purpose: selected.key as PurposeCode }, { purpose: selected.key as PurposeCode })
                  }
                />
                <MoneyField
                  label='Сумма'
                  value={draft.amount}
                  error={problemFor('amount')}
                  hint={product ? `От ${formatMoney(product.minAmount)} до ${formatMoney(product.maxAmount)}` : undefined}
                  onChange={(v) => change({ amount: v }, v == null ? { clearAmount: true } : { amount: v, clearAmount: false })}
                />
                <Select
                  label='Срок'
                  block
                  options={TERMS.filter((t) => !product || (t >= product.minTermMonths && t <= product.maxTermMonths)).map((t) => ({
                    key: String(t),
                    content: formatMonths(t),
                  }))}
                  selected={draft.termMonths ? String(draft.termMonths) : undefined}
                  error={problemFor('termMonths')}
                  onChange={({ selected }) =>
                    selected && change({ termMonths: Number(selected.key) }, { termMonths: Number(selected.key) })
                  }
                />
              </div>
              <Textarea
                label='Задача своими словами (необязательно)'
                aria-label='Задача своими словами (необязательно)'
                block
                minRows={2}
                maxLength={2000}
                value={draft.purposeDescription}
                onChange={(_, { value }) => change({ purposeDescription: value }, { purposeDescription: value })}
              />
              {app.estimate && (
                <div className='sc-estimate'>
                  <Fact label='Платёж в месяц (предварительно)'>{formatMoney(app.estimate.monthlyPayment)}</Fact>
                  <Fact label='Ставка от'>{app.estimate.rate}%</Fact>
                  <Fact label='Переплата ≈'>{formatMoney(app.estimate.overpayment)}</Fact>
                </div>
              )}
              {product && (
                <Typography.Text view='primary-small' color='secondary'>
                  {product.collateralTitle}. {product.guaranteeRequired ? 'Нужно поручительство собственника. ' : ''}
                  {product.repaymentTitle}.
                </Typography.Text>
              )}
            </Card>
          )}

          {step === 1 && (
            <Card title='Подтверждающий документ'>
              <Typography.Text view='primary-medium' color='secondary'>
                Приложите отчёт о финансовых результатах или декларацию по УСН — распознаем цифры и подставим их в заявку.
                Тогда банку не придётся запрашивать документы отдельно.
              </Typography.Text>
              <DocumentUpload appId={app.id} onUploaded={autofill} />
              <DocumentList app={app} onApply={applyDocument} />
            </Card>
          )}

          {step === 1 && (
            <Card title='Финансы бизнеса'>
              <Typography.Text view='primary-medium' color='secondary'>
                Достаточно примерных цифр за последний год — банк сверит их с данными ФНС и отчётностью.
              </Typography.Text>
              <div className='sc-grid sc-grid--2'>
                <MoneyField
                  label='Выручка за год'
                  value={f.finance?.annualRevenue}
                  error={problemFor('form.finance.annualRevenue')}
                  onChange={(v) => setForm({ finance: { annualRevenue: v } })}
                />
                <MoneyField
                  label='Чистая прибыль за год'
                  value={f.finance?.netProfit}
                  onChange={(v) => setForm({ finance: { netProfit: v } })}
                />
                <MoneyField
                  label='Платежи по текущим кредитам в месяц'
                  value={f.finance?.monthlyLoanPayments}
                  hint='Укажите 0, если кредитов нет'
                  error={problemFor('form.finance.monthlyLoanPayments')}
                  onChange={(v) => setForm({ finance: { monthlyLoanPayments: v } })}
                />
                <Input
                  label='Сотрудников'
                  block
                  inputMode='numeric'
                  value={f.finance?.employees?.toString() ?? ''}
                  onChange={(_, { value }) => {
                    const n = value.replace(/\D/g, '');
                    setForm({ finance: { employees: n ? Number(n) : null } });
                  }}
                />
              </div>
            </Card>
          )}

          {step === 2 && (
            <Card title='Обеспечение'>
              {!needsCollateral && !product?.guaranteeRequired && (
                <Plate view='positive' title='Обеспечение не нужно'>
                  Для продукта «{product?.name ?? '—'}» залог и поручительство не требуются.
                </Plate>
              )}
              {needsCollateral && (
                <>
                  <Typography.Text view='primary-medium' color='secondary'>
                    {product?.collateral === 'REQUIRED'
                      ? 'Для этого продукта нужен залог — обычно это приобретаемое имущество.'
                      : 'Залог не обязателен, но снижает ставку.'}
                  </Typography.Text>
                  <div className='sc-grid sc-grid--2'>
                    <Select
                      label='Что будет в залоге'
                      block
                      options={COLLATERAL_TYPES}
                      selected={f.collateral?.type ?? undefined}
                      error={problemFor('form.collateral.type')}
                      onChange={({ selected }) =>
                        setForm({ collateral: { type: (selected?.key ?? null) as NonNullable<ApplicationForm['collateral']>['type'] } })
                      }
                    />
                    <MoneyField
                      label='Примерная стоимость'
                      value={f.collateral?.value}
                      error={problemFor('form.collateral.value')}
                      onChange={(v) => setForm({ collateral: { value: v } })}
                    />
                  </div>
                  <Textarea
                    label='Описание (марка, модель, адрес)'
                    aria-label='Описание (марка, модель, адрес)'
                    block
                    minRows={2}
                    value={f.collateral?.description ?? ''}
                    onChange={(_, { value }) => setForm({ collateral: { description: value } })}
                  />
                </>
              )}
              {product?.guaranteeRequired && (
                <Checkbox
                  label='Собственник бизнеса готов стать поручителем'
                  checked={f.guarantee?.ownerGuarantee ?? false}
                  error={problemFor('form.guarantee.ownerGuarantee')}
                  onChange={(_, { checked }) => setForm({ guarantee: { ownerGuarantee: checked } })}
                />
              )}
            </Card>
          )}

          {step === 3 && (
            <>
              <Card title='Компания'>
                {company.data ? (
                  <div className='sc-facts'>
                    <Fact label='Наименование'>{company.data.displayName}</Fact>
                    <Fact label='ИНН'>{company.data.inn}</Fact>
                    <Fact label='В бизнесе'>{formatAge(company.data.businessAgeMonths)}</Fact>
                    <Fact label='Вид деятельности'>
                      {company.data.mainActivity ? `${company.data.mainActivity.code} — ${company.data.mainActivity.name}` : '—'}
                    </Fact>
                  </div>
                ) : (
                  <Loading />
                )}
                <Typography.Text view='primary-small' color='secondary'>
                  Сведения подставлены из {company.data?.source.register ?? 'реестра'} — вводить их не нужно.
                </Typography.Text>
              </Card>
              <Card title='Условия и финансы'>
                <div className='sc-facts'>
                  <Fact label='Продукт'>{product?.name}</Fact>
                  <Fact label='Сумма и срок'>
                    {formatMoney(draft.amount)} · {formatMonths(draft.termMonths)}
                  </Fact>
                  <Fact label='Выручка за год'>{formatMoney(f.finance?.annualRevenue)}</Fact>
                  <Fact label='Платежи по кредитам'>{formatMoney(f.finance?.monthlyLoanPayments)} в месяц</Fact>
                  {f.collateral?.type && (
                    <Fact label='Залог'>
                      {COLLATERAL_TITLES[f.collateral.type] ?? f.collateral.type} · {formatMoney(f.collateral.value)}
                    </Fact>
                  )}
                  {f.guarantee?.ownerGuarantee && <Fact label='Поручительство'>собственник бизнеса</Fact>}
                </div>
                {app.requiredDocuments.length > 0 && (
                  <Plate view='common' title='Понадобятся документы'>
                    {app.requiredDocuments.join('; ')}. Если банку они понадобятся, запрос придёт сюда, в кабинет.
                  </Plate>
                )}
              </Card>
              <Card title='Согласия'>
                <Checkbox
                  label='Согласен на получение банком моей кредитной истории из бюро кредитных историй (218-ФЗ «О кредитных историях»)'
                  checked={draft.bkiConsent}
                  error={problemFor('bkiConsent')}
                  onChange={(_, { checked }) => change({ bkiConsent: checked }, { bkiConsent: checked })}
                />
                <Checkbox
                  label='Подтверждаю, что сведения в заявке достоверны'
                  checked={f.confirmations?.dataAccurate ?? false}
                  error={problemFor('form.confirmations.dataAccurate')}
                  onChange={(_, { checked }) => setForm({ confirmations: { dataAccurate: checked } })}
                />
              </Card>
            </>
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
          {submit.error && !(submit.error instanceof ApiError && submit.error.code === 'INCOMPLETE_APPLICATION') && (
            <ErrorPlate error={submit.error} title='Не удалось отправить' />
          )}

          <div className='sc-row sc-wizard__nav'>
            {step > 0 && (
              <Button view='secondary' onClick={() => setStep(step - 1)}>
                Назад
              </Button>
            )}
            {step < STEPS.length - 1 ? (
              <Button view='accent' loading={saveState === 'saving'} onClick={async () => { if (await flush()) setStep(step + 1); }}>
                Далее
              </Button>
            ) : (
              <Button view='accent' loading={submit.isPending || saveState === 'saving'} onClick={() => void send()}>
                Отправить заявку
              </Button>
            )}
            <span className='sc-spacer' />
            <Button
              view='text'
              loading={cancel.isPending}
              onClick={() => {
                if (window.confirm('Удалить черновик заявки?')) cancel.mutate(undefined, { onSuccess: () => {
                  window.clearTimeout(timer.current);
                  pending.current = {};
                  navigate('/applications');
                } });
              }}
            >
              Удалить черновик
            </Button>
          </div>
        </div>
      </div>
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
