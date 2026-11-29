import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { Plate } from '@alfalab/core-components-plate';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import {
  AiNote,
  useFormDraft,
  Card,
  COLLATERAL_TITLES,
  DocumentItem,
  ErrorPlate,
  Fact,
  formatAge,
  formatDate,
  formatDateTime,
  formatMoney,
  formatNumber,
  numericField,
  textField,
  isFiniteNumber,
  Loading,
  Page,
  StatusBadge,
  type Dossier,
} from '@smartcredit/shared';
import { useAssign, useDecide, useDossier, useDownloadDocument, useRequestInfo, useSummary, type DecisionInput } from '../api';

const OUTCOME_TITLES: Record<string, string> = {
  APPROVED: 'Одобрить',
  COUNTER_OFFER: 'Одобрить на других условиях',
  REJECTED: 'Отказать',
  INFO_REQUESTED: 'Запросить данные',
  MANUAL_REVIEW: 'Ручное рассмотрение',
};

const pct = (x: unknown) => (isFiniteNumber(x) ? `${(x * 100).toFixed(1).replace('.0', '')}%` : '—');

export function DossierPage() {
  const location = useLocation();
  const queueSearch = typeof location.state?.queueSearch === 'string' && location.state.queueSearch.startsWith('?') ? location.state.queueSearch : '';
  const { id = '' } = useParams();
  const { data: d, isLoading, error } = useDossier(id);
  if (isLoading) return <Page title='Досье'><Loading /></Page>;
  if (error || !d) return <Page title='Досье'><ErrorPlate error={error} /></Page>;
  const a = d.application;

  return (
    <Page
      title={`${a.number} · ${d.company.displayName}`}
      subtitle={
        <>
          <Link to={`/${queueSearch}`}>← Очередь</Link> · ИНН {d.company.inn} · {a.productName} · {formatMoney(a.amount)} на {a.termMonths} мес.
        </>
      }
      actions={<StatusBadge status={a.status} title={a.statusTitle} />}
    >
      <div className='sc-dossier'>
        <div className='sc-stack'>
          <SummaryCard id={d.application.id} />
          <ScoringCard d={d} />
          <SystemDecisionCard d={d} />
          <ApplicationCard d={d} />
          <CompanyCard d={d} />
          <FinancialsCard d={d} />
          <DocumentsCard d={d} />
          <CreditHistoryCard d={d} />
          <SourcesCard d={d} />
        </div>
        <div className='sc-stack sc-dossier__side'>
          <ActionsCard d={d} />
          <ClientSideCard d={d} />
          <Card title='История'>
            <ul className='sc-timeline'>
              {[...d.timeline].reverse().map((t) => (
                <li key={t.id} className='sc-timeline__item'>
                  <span className='sc-timeline__dot' />
                  <div>
                    <div className='sc-strong'>{t.title}</div>
                    {t.description && <div className='sc-small'>{t.description}</div>}
                    <div className='sc-muted sc-small'>
                      {formatDateTime(t.at)} · {t.actor}
                    </div>
                  </div>
                </li>
              ))}
            </ul>
          </Card>
        </div>
      </div>
    </Page>
  );
}

function SummaryCard({ id }: { id: string }) {
  const { data, isLoading, error } = useSummary(id);
  return (
    <Card title='Саммари досье' aside={data && <AiNote source={data.source} model={data.model} role='bank' />}>
      {isLoading && <Typography.Text view='primary-small' color='secondary'>Готовим саммари…</Typography.Text>}
      {error && <ErrorPlate error={error} />}
      {data && (
        <>
          <Typography.Text view='primary-medium' tag='p'>
            {data.summary}
          </Typography.Text>
          <div className='sc-summary'>
            {data.risks.length > 0 && <SummaryList title='Риски' items={data.risks} tone='warn' />}
            {data.strengths.length > 0 && <SummaryList title='Сильные стороны' items={data.strengths} tone='ok' />}
            {data.questions.length > 0 && <SummaryList title='Что уточнить у клиента' items={data.questions} tone='info' />}
          </div>
        </>
      )}
    </Card>
  );
}

function SummaryList({ title, items, tone }: { title: string; items: string[]; tone: 'warn' | 'ok' | 'info' }) {
  return (
    <div>
      <div className='sc-strong sc-small'>{title}</div>
      <ul className='sc-doc__checks'>
        {items.map((i) => (
          <li key={i} className={tone === 'ok' ? 'sc-doc__check--ok' : tone === 'warn' ? 'sc-doc__check--warn' : 'sc-doc__check--info'}>
            {i}
          </li>
        ))}
      </ul>
    </div>
  );
}

function ScoringCard({ d }: { d: Dossier }) {
  const s = d.scoring;
  if (!s) return <Card title='Скоринг'><Typography.Text view='primary-medium' color='secondary'>Скоринг ещё не рассчитан</Typography.Text></Card>;
  return (
    <Card title='Скоринг' aside={<span className='sc-muted sc-small'>{s.modelVersion} · {formatDateTime(s.createdAt)}</span>}>
      <div className='sc-score'>
        <div className={`sc-score__value sc-grade--${s.grade}`}>
          <span>{s.score}</span>
          <small>грейд {s.grade}</small>
        </div>
        <div className='sc-facts'>
          <Fact label='Вероятность дефолта (иллюстрация)'>{(s.pd * 100).toFixed(1)}%</Fact>
          <Fact label='Категория качества (по мотивам 590-П)'>{s.qualityCategory}</Fact>
        </div>
      </div>
      <table className='sc-table sc-factors'>
        <thead>
          <tr>
            <th>Фактор</th>
            <th>Значение</th>
            <th>Баллы</th>
            <th>Пояснение</th>
          </tr>
        </thead>
        <tbody>
          {s.factors.map((f) => (
            <tr key={f.code}>
              <td>{f.title}</td>
              <td>{f.value}</td>
              <td className={f.points > 0 ? 'sc-pos' : f.points < 0 ? 'sc-neg' : ''}>{f.points > 0 ? `+${f.points}` : f.points}</td>
              <td className='sc-small'>{f.explanation}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

function SystemDecisionCard({ d }: { d: Dossier }) {
  if (!d.decisions.length) return null;
  return (
    <Card title='Решения'>
      {[...d.decisions].reverse().map((dec) => {
        const debtLoad = numericField(dec.metrics, 'debtLoad');
        const maxDebtLoad = numericField(dec.metrics, 'maxDebtLoad');
        const rate = numericField(dec.metrics, 'rate');
        const revenueForLoad = numericField(dec.metrics, 'revenueForLoad');
        const verifiedRevenueSource = textField(dec.metrics, 'verifiedRevenueSource');
        const existingMonthlyPayments = numericField(dec.metrics, 'existingMonthlyPayments');
        return (
          <div key={dec.id} className='sc-decision'>
            <div className='sc-row'>
              <span className='sc-strong'>{OUTCOME_TITLES[dec.outcome]}</span>
              {dec.recommendation && <span className='sc-flag'>Рекомендация системы: {OUTCOME_TITLES[dec.recommendation]}</span>}
              <span className='sc-muted sc-small'>
                {dec.decidedBy === 'SYSTEM' ? `Конвейер · ${dec.policyVersion}` : `Специалист: ${dec.employeeName ?? '—'}`} · {formatDateTime(dec.createdAt)}
              </span>
            </div>
            <ul className='sc-plain-list'>
              {dec.reasons.map((r) => (
                <li key={r.code + r.title}>{r.title}</li>
              ))}
            </ul>
            {dec.decidedBy === 'SYSTEM' && debtLoad !== undefined && (
              <div className='sc-facts sc-metrics'>
                <Fact label='Нагрузка с новым платежом'>{pct(debtLoad)} (порог {pct(maxDebtLoad)})</Fact>
                <Fact label='Ставка'>{rate === undefined ? '—' : `${formatNumber(rate)}%`}</Fact>
                <Fact label='Выручка для расчёта'>
                  {formatMoney(revenueForLoad)} {verifiedRevenueSource ? `(${verifiedRevenueSource})` : '(заявленная)'}
                </Fact>
                <Fact label='Текущие платежи'>{formatMoney(existingMonthlyPayments)} в месяц</Fact>
              </div>
            )}
            {dec.comment && <div className='sc-small sc-muted'>Комментарий: {dec.comment}</div>}
          </div>
        );
      })}
    </Card>
  );
}

function ApplicationCard({ d }: { d: Dossier }) {
  const a = d.application;
  const f = a.form;
  return (
    <Card title='Заявка'>
      <div className='sc-facts'>
        <Fact label='Продукт'>{a.productName} · базовая ставка {a.productBaseRate}%</Fact>
        <Fact label='Сумма и срок'>{formatMoney(a.amount)} на {a.termMonths} мес.</Fact>
        <Fact label='Цель'>{a.purposeTitle}</Fact>
        <Fact label='Отправлена'>{formatDateTime(a.submittedAt)}</Fact>
        <Fact label='Выручка за год (со слов клиента)'>{formatMoney(f.finance?.annualRevenue)}</Fact>
        <Fact label='Чистая прибыль (со слов клиента)'>{formatMoney(f.finance?.netProfit)}</Fact>
        <Fact label='Платежи по кредитам (со слов клиента)'>{formatMoney(f.finance?.monthlyLoanPayments)} в месяц</Fact>
        <Fact label='Согласие на запрос в БКИ'>{a.bkiConsentAt ? formatDateTime(a.bkiConsentAt) : 'нет'}</Fact>
        {f.collateral?.type && <Fact label='Залог'>{COLLATERAL_TITLES[f.collateral.type] ?? f.collateral.type} · {formatMoney(f.collateral.value)}</Fact>}
        {f.guarantee?.ownerGuarantee && <Fact label='Поручительство'>собственник бизнеса</Fact>}
      </div>
      {a.purposeDescription && <Typography.Text view='primary-small' tag='p'>«{a.purposeDescription}»</Typography.Text>}
    </Card>
  );
}

function CompanyCard({ d }: { d: Dossier }) {
  const c = d.company;
  return (
    <Card title='Компания' aside={<span className='sc-muted sc-small'>{c.source.format}</span>}>
      <div className='sc-facts'>
        <Fact label={c.kind === 'UL' ? 'ОГРН' : 'ОГРНИП'}>{c.ogrn}</Fact>
        <Fact label='Статус'>{c.statusTitle}</Fact>
        <Fact label='В бизнесе'>{formatAge(c.businessAgeMonths)}</Fact>
        <Fact label='ОКВЭД'>{c.mainActivity ? `${c.mainActivity.code} — ${c.mainActivity.name}` : '—'}</Fact>
        <Fact label={c.headTitle ?? 'Руководитель'}>{c.headName}</Fact>
        {c.founders.length > 0 && <Fact label='Учредители'>{c.founders.map((x) => `${x.name}${x.sharePercent ? ` (${x.sharePercent}%)` : ''}`).join(', ')}</Fact>}
        <TaxpayerFacts t={d.taxpayer} />
      </div>
    </Card>
  );
}

function TaxpayerFacts({ t }: { t: Dossier['taxpayer'] }) {
  if (!t) return null;
  return (
    <>
      <Fact label='Численность (ФНС)'>{t.averageHeadcount}</Fact>
      <Fact label='Режим налогообложения'>{t.taxRegimes.join(', ')}</Fact>
      <Fact label='Категория МСП'>{t.smbCategory ?? '—'}</Fact>
      <Fact label='Недоимка'>{formatMoney(t.arrears)}</Fact>
      <Fact label='Признаки риска ФНС'>
        {[t.massAddress && 'массовый адрес', t.massHead && 'массовый руководитель', t.unreliableInfo && 'недостоверность'].filter(Boolean).join(', ') || 'нет'}
      </Fact>
    </>
  );
}

function FinancialsCard({ d }: { d: Dossier }) {
  const s = d.statements;
  const t = d.turnover;
  if (!s && !t) return null;
  return (
    <Card title='Финансы из источников'>
      {s && (
        <div className='sc-facts'>
          <Fact label={`Выручка, стр. 2110 (ГИР БО, ${s.year})`}>{formatMoney(s.revenue)}</Fact>
          <Fact label='Чистая прибыль, стр. 2400'>{formatMoney(s.netProfit)}</Fact>
          <Fact label='Проценты к уплате, стр. 2330'>{formatMoney(s.interestPayable)}</Fact>
          <Fact label='Активы, стр. 1600'>{formatMoney(s.totalAssets)}</Fact>
          <Fact label='Капитал, стр. 1300'>{formatMoney(s.equity)}</Fact>
          <Fact label='Заёмные средства, стр. 1410 + 1510'>
            {formatMoney(s.borrowings)}
          </Fact>
        </div>
      )}
      {t && (
        <div className='sc-facts'>
          <Fact label='Клиент банка'>{t.isClient ? `да, обороты за ${t.months} мес.` : 'нет'}</Fact>
          {t.isClient && <Fact label='Среднемесячные поступления'>{formatMoney(t.averageMonthlyCredit)}</Fact>}
        </div>
      )}
    </Card>
  );
}

function DocumentsCard({ d }: { d: Dossier }) {
  const download = useDownloadDocument(d.application.id);
  if (d.documents.length === 0) return null;
  return (
    <Card title='Документы клиента' aside={<span className='sc-muted sc-small'>распознаны автоматически, сверены с заявкой и источниками</span>}>
      <ul className='sc-doclist'>
        {d.documents.map((doc) => (
          <DocumentItem key={doc.id} doc={doc} onDownload={() => download.mutate(doc)} />
        ))}
      </ul>
      {download.error && <ErrorPlate error={download.error} />}
    </Card>
  );
}

function CreditHistoryCard({ d }: { d: Dossier }) {
  const b = d.creditReport;
  if (!b) return null;
  return (
    <Card title='Кредитная история (БКИ)' aside={<span className='sc-muted sc-small'>Отчёт {b.reportId.slice(0, 8)} от {formatDate(b.generatedAt)}</span>}>
      <div className='sc-facts'>
        <Fact label='Действующих обязательств'>{b.summary.activeObligations}</Fact>
        <Fact label='Платежи в месяц'>{formatMoney(b.summary.monthlyPayments)}</Fact>
        <Fact label='Текущая просрочка'>{formatMoney(b.summary.currentOverdue)}</Fact>
        <Fact label='Худшая просрочка за 24 мес.'>{b.summary.worstOverdueDays24m} дн.</Fact>
        <Fact label='Запросов за 30 / 180 дней'>
          {b.inquiries30d} / {b.inquiries180d}
        </Fact>
        <Fact label='Отказов за 180 дней'>{b.rejections180d}</Fact>
      </div>
      {b.obligations.length > 0 && (
        <table className='sc-table'>
          <thead>
            <tr>
              <th>Обязательство</th>
              <th>Кредитор</th>
              <th>Сумма</th>
              <th>Остаток</th>
              <th>Платёж</th>
              <th>Просрочка</th>
            </tr>
          </thead>
          <tbody>
            {b.obligations.map((o, i) => (
              <tr key={i}>
                <td>{o.type}</td>
                <td>{o.creditor}</td>
                <td>{formatMoney(o.amount)}</td>
                <td>{formatMoney(o.outstanding)}</td>
                <td>{formatMoney(o.monthlyPayment)}</td>
                <td className={o.worstOverdueDays24m > 0 ? 'sc-neg' : ''}>{o.worstOverdueDays24m ? `${o.worstOverdueDays24m} дн.` : 'нет'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Card>
  );
}

function SourcesCard({ d }: { d: Dossier }) {
  return (
    <Card title='Источники'>
      <table className='sc-table'>
        <thead>
          <tr>
            <th>Источник</th>
            <th>Ответ</th>
            <th>Время</th>
            <th>Получен</th>
          </tr>
        </thead>
        <tbody>
          {d.sources.map((s) => (
            <tr key={s.source}>
              <td>{s.title}</td>
              <td className={s.status === 'UNAVAILABLE' ? 'sc-neg' : s.status === 'OK' ? 'sc-pos' : ''} title={s.error ?? undefined}>
                {s.statusTitle}
              </td>
              <td>{s.latencyMs != null ? `${formatNumber(s.latencyMs)} мс` : '—'}</td>
              <td>{formatDateTime(s.receivedAt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <Typography.Text view='primary-small' color='secondary'>
        Источники смоделированы по официальным форматам (ФНС, ФСБУ 4/2023, 218-ФЗ) — см. docs/sources.md.
      </Typography.Text>
    </Card>
  );
}

function ClientSideCard({ d }: { d: Dossier }) {
  if (!d.offer && !d.infoRequest && !d.contract) return null;
  return (
    <Card title='У клиента'>
      <ClientOffer offer={d.offer} />
      <ClientInfoRequest request={d.infoRequest} />
      <ClientContract contract={d.contract} />
    </Card>
  );
}

function ClientOffer({ offer }: { offer: Dossier['offer'] }) {
  if (!offer) return null;
  return (
    <Fact label={`Предложение (${offer.state === 'ACTIVE' ? 'ждёт ответа' : offer.state === 'ACCEPTED' ? 'принято' : offer.state})`}>
      {offer.productName}: {formatMoney(offer.amount)} на {offer.termMonths} мес. под {offer.rate}%, платёж {formatMoney(offer.monthlyPayment)}
    </Fact>
  );
}

function ClientInfoRequest({ request }: { request: Dossier['infoRequest'] }) {
  if (!request) return null;
  return (
    <Fact label={`Запрос информации (${request.requestedBy}, ${request.state === 'OPEN' ? 'ждёт ответа' : 'отвечен'})`}>
      {request.question}
      {request.answer && <div className='sc-small'>Ответ клиента: {request.answer}</div>}
    </Fact>
  );
}

function ClientContract({ contract }: { contract: Dossier['contract'] }) {
  if (!contract) return null;
  return (
    <Fact label={`Договор ${contract.number}`}>
      подписан {formatDateTime(contract.signedAt)} ({contract.signatureId})
      {contract.disbursedAt && `, выдан ${formatDateTime(contract.disbursedAt)} на счёт ${contract.loanAccount}`}
    </Fact>
  );
}

/** Нейтральные заготовки: конкретику аналитик дописывает сам — шаблон не должен утверждать то, чего нет в досье. */
const TEMPLATES: Record<DecisionInput['outcome'], string> = {
  APPROVED: 'Кредит одобрен: специалист банка проверил заявку и сведения из источников.',
  COUNTER_OFFER: 'Банк готов выдать кредит на других условиях — так платёж останется комфортным для бизнеса.',
  REJECTED: 'Сейчас банк не может выдать кредит. Причина: ',
};

function ActionsCard({ d }: { d: Dossier }) {
  const assign = useAssign(d.application.id);
  const { actions } = d;
  if (!actions.canDecide && !actions.canRequestInfo && !actions.canAssign) {
    return (
      <Card title='Действия'>
        <Typography.Text view='primary-medium' color='secondary'>
          Сейчас заявка не требует решения специалиста.
        </Typography.Text>
      </Card>
    );
  }
  return (
    <Card title='Действия' className='sc-actions'>
      <Typography.Text view='primary-small' color='secondary'>
        {d.application.assignee ? `В работе у: ${d.application.assignee}` : 'Заявка ещё не назначена'}
      </Typography.Text>
      {actions.canAssign && (
        <Button view='secondary' size={40} loading={assign.isPending} onClick={() => assign.mutate()}>
          Взять в работу
        </Button>
      )}
      {actions.canDecide && <DecisionForm d={d} />}
      {actions.canRequestInfo && <InfoRequestForm appId={d.application.id} />}
    </Card>
  );
}

function DecisionForm({ d }: { d: Dossier }) {
  const decide = useDecide(d.application.id);
  const { actions } = d;
  const rec = d.recommendedOffer;
  const { values: form, setField, clear } = useFormDraft('decision:' + d.application.id, {
    outcome: 'APPROVED' as DecisionInput['outcome'],
    amount: String(rec?.amount ?? d.application.amount ?? ''),
    term: String(rec?.termMonths ?? d.application.termMonths ?? ''),
    rate: rec ? String(rec.rate) : '', message: TEMPLATES.APPROVED, comment: '',
  });
  const { outcome, amount, term, rate, message, comment } = form;
  const setOutcome = (value: DecisionInput['outcome']) => setField('outcome', value);
  const setAmount = (value: string) => setField('amount', value);
  const setTerm = (value: string) => setField('term', value);
  const setRate = (value: string) => setField('rate', value);
  const setMessage = (value: string) => setField('message', value);
  const setComment = (value: string) => setField('comment', value);
  const [validationError, setValidationError] = useState<string | null>(null);

  const submit = () => {
    setValidationError(null);
    if (message.trim().length < 5) {
      setValidationError('Добавьте объяснение для клиента не короче 5 символов.');
      return;
    }
    const body: DecisionInput = { outcome, clientMessage: message.trim(), comment: comment.trim() || null, amount: null, termMonths: null, rate: null };
    if (outcome !== 'REJECTED') {
      const parsedAmount = amount.trim() ? Number(amount.replace(/\s/g, '')) : Number.NaN;
      const parsedTerm = term.trim() ? Number(term) : Number.NaN;
      const normalizedRate = rate.trim().replace(',', '.');
      const parsedRate = normalizedRate ? Number(normalizedRate) : Number.NaN;
      if (!Number.isSafeInteger(parsedAmount) || parsedAmount <= 0) {
        setValidationError('Укажите сумму целым числом больше нуля.');
        return;
      }
      if (d.application.productMinAmount != null && parsedAmount < d.application.productMinAmount) {
        setValidationError(`Минимальная сумма для продукта — ${formatMoney(d.application.productMinAmount)}.`);
        return;
      }
      if (d.application.productMaxAmount != null && parsedAmount > d.application.productMaxAmount) {
        setValidationError(`Максимальная сумма для продукта — ${formatMoney(d.application.productMaxAmount)}.`);
        return;
      }
      if (actions.decisionLimit != null && parsedAmount > actions.decisionLimit) {
        setValidationError(`Сумма выше вашего лимита решения ${formatMoney(actions.decisionLimit)}.`);
        return;
      }
      if (!Number.isSafeInteger(parsedTerm) || parsedTerm <= 0) {
        setValidationError('Укажите срок целым числом месяцев больше нуля.');
        return;
      }
      if (d.application.productMinTerm != null && parsedTerm < d.application.productMinTerm) {
        setValidationError(`Минимальный срок для продукта — ${d.application.productMinTerm} мес.`);
        return;
      }
      if (d.application.productMaxTerm != null && parsedTerm > d.application.productMaxTerm) {
        setValidationError(`Максимальный срок для продукта — ${d.application.productMaxTerm} мес.`);
        return;
      }
      if (!/^\d+(?:\.\d{1,2})?$/.test(normalizedRate) || !Number.isFinite(parsedRate) || parsedRate <= 0 || parsedRate > 100) {
        setValidationError('Ставка должна быть числом больше 0 и не выше 100%.');
        return;
      }
      body.amount = parsedAmount;
      body.termMonths = parsedTerm;
      body.rate = parsedRate;
    }
    decide.mutate(body, { onSuccess: clear });
  };

  return (
    <>
      {rec && (
        <Plate view='common' title='Рекомендация системы'>
          {formatMoney(rec.amount)} на {rec.termMonths} мес. под {rec.rate}% — платёж {formatMoney(rec.monthlyPayment)}
        </Plate>
      )}
      <div className='sc-segment' role='radiogroup'>
        {(['APPROVED', 'COUNTER_OFFER', 'REJECTED'] as const).map((o) => (
          <button
            key={o}
            role='radio'
            aria-checked={outcome === o}
            className={`sc-segment__item ${outcome === o ? 'sc-segment__item--active' : ''}`}
            onClick={() => {
              setOutcome(o);
              setMessage(TEMPLATES[o]);
              setValidationError(null);
            }}
          >
            {OUTCOME_TITLES[o]}
          </button>
        ))}
      </div>
      {outcome !== 'REJECTED' && (
        <div className='sc-grid sc-actions__terms'>
          <Input
            className='sc-actions__amount'
            label='Сумма, ₽'
            block
            inputMode='numeric'
            value={amount ? formatNumber(Number(amount)) : ''}
            onChange={(_, { value }) => { setAmount(value.replace(/\D/g, '')); setValidationError(null); }}
          />
          <Input label='Срок, мес.' block value={term} onChange={(_, { value }) => { setTerm(value.replace(/\D/g, '')); setValidationError(null); }} />
          <Input label='Ставка, %' block value={rate} placeholder='по грейду' onChange={(_, { value }) => { setRate(value); setValidationError(null); }} />
        </div>
      )}
      <Textarea label='Объяснение для клиента' aria-label='Объяснение для клиента' hint='Минимум 5 символов' block minRows={3} value={message} onChange={(_, { value }) => { setMessage(value); setValidationError(null); }} />
      <Textarea label='Внутренний комментарий (аудит)' aria-label='Внутренний комментарий (аудит)' block minRows={2} value={comment} onChange={(_, { value }) => { setComment(value); setValidationError(null); }} />
      {validationError && <Plate view='negative' title='Проверьте условия'>{validationError}</Plate>}
      {actions.decisionLimit != null && (
        <Typography.Text view='primary-small' color='secondary'>
          Ваш лимит решения — {formatMoney(actions.decisionLimit)}; выше — решение руководителя.
        </Typography.Text>
      )}
      <Button view='accent' block loading={decide.isPending} disabled={decide.isPending || message.trim().length < 5} onClick={submit}>
        Принять решение
      </Button>
      {decide.error && <ErrorPlate error={decide.error} title='Решение не принято' />}
    </>
  );
}

function InfoRequestForm({ appId }: { appId: string }) {
  const requestInfo = useRequestInfo(appId);
  const { values: { question, docs }, setField, clear } = useFormDraft('info-request:' + appId, { question: '', docs: '' });
  const setQuestion = (value: string) => setField('question', value);
  const setDocs = (value: string) => setField('docs', value);
  return (
    <details className='sc-details'>
      <summary>Запросить информацию у клиента</summary>
      <Textarea label='Вопрос клиенту' aria-label='Вопрос клиенту' hint='Минимум 5 символов' block minRows={2} value={question} onChange={(_, { value }) => setQuestion(value)} />
      <Input label='Документы (через точку с запятой)' block value={docs} onChange={(_, { value }) => setDocs(value)} />
      <Button
        view='secondary'
        block
        loading={requestInfo.isPending}
        disabled={question.trim().length < 5}
        onClick={() => requestInfo.mutate({ question, requiredDocuments: docs.split(';').map((x) => x.trim()).filter(Boolean) }, { onSuccess: clear })}
      >
        Отправить запрос в кабинет клиента
      </Button>
      {requestInfo.error && <ErrorPlate error={requestInfo.error} />}
    </details>
  );
}
