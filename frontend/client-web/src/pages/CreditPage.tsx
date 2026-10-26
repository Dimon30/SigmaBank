import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router';
import {
  AiNote,
  Card,
  ErrorPlate,
  formatMoney,
  formatMonths,
  Loading,
  Page,
  useAuth,
  type PurposeCode,
  type Recommendation,
} from '@smartcredit/shared';
import { useCreateDraft, useParseTask, usePurposes, useRecommendations } from '../api';
import { MoneyField } from '../components/MoneyField';
import { trackProductEvent } from '../analytics';

const TERMS = [3, 6, 12, 18, 24, 36, 48, 60, 84];

export function CreditPage() {
  const { token } = useAuth();
  const navigate = useNavigate();
  const purposes = usePurposes();
  const recommend = useRecommendations();
  const createDraft = useCreateDraft();
  const [purpose, setPurpose] = useState<PurposeCode | null>(null);
  const [amount, setAmount] = useState<number | null>(1_500_000);
  const [term, setTerm] = useState(24);
  const [description, setDescription] = useState('');
  const parse = useParseTask();
  useEffect(() => { trackProductEvent(token, 'CREDIT_OPENED'); }, [token]);
  useEffect(() => { if (recommend.data) trackProductEvent(token, 'RECOMMENDATIONS_VIEWED'); }, [token, recommend.data]);

  /** Описание своими словами → цель, сумма и срок; если хватает данных — сразу подбираем продукты. */
  const understand = () =>
    parse.mutate(description, {
      onSuccess: (r) => {
        const nextPurpose = r.purpose ?? purpose;
        const nextAmount = r.amount ?? amount;
        const nextTerm = r.termMonths ? TERMS.reduce((a, b) => (Math.abs(b - r.termMonths!) < Math.abs(a - r.termMonths!) ? b : a)) : term;
        if (r.purpose) setPurpose(r.purpose);
        if (r.amount) setAmount(r.amount);
        if (r.termMonths) setTerm(nextTerm);
        if (nextPurpose && nextAmount && nextAmount <= 500_000_000) recommend.mutate({ purpose: nextPurpose, amount: nextAmount, termMonths: nextTerm });
      },
    });

  const canSearch = purpose != null && amount != null && amount > 0 && amount <= 500_000_000;
  const recommendationsCurrent = !recommend.isPending && recommend.variables?.purpose === purpose
    && recommend.variables?.amount === amount && recommend.variables?.termMonths === term;

  const search = () => {
    if (purpose && amount && amount <= 500_000_000) recommend.mutate({ purpose, amount, termMonths: term });
  };

  const apply = (r: Recommendation) => {
    if (!recommendationsCurrent || !recommend.variables || !r.available || createDraft.isPending) return;
    createDraft.mutate(
      {
        productCode: r.product.code,
        amount: r.amount,
        termMonths: r.termMonths,
        purpose: recommend.variables.purpose,
        purposeDescription: description.trim() || undefined,
      },
      { onSuccess: (app) => navigate(`/applications/${app.id}`) },
    );
  };

  return (
    <div className='sigma-credit'><Page title='Кредит для бизнеса. Под ваши задачи.' subtitle='Три вопроса — и мы покажем подходящие продукты с расчётом платежа'>
      <div className='sc-stack'>
        <Card title='1. На что нужны деньги?'>
          {purposes.isLoading && <Loading />}
          <div className='sc-tiles'>
            {purposes.data?.map((p) => (
              <button
                key={p.code}
                type='button'
                className={`sc-tile ${purpose === p.code ? 'sc-tile--active' : ''}`}
                aria-pressed={purpose === p.code}
                onClick={() => setPurpose(p.code)}
              >
                <span className='sc-tile__title'>{p.title}</span>
                <span className='sc-tile__hint'>{p.hint}</span>
              </button>
            ))}
          </div>
          <Textarea
            label='Опишите задачу своими словами (необязательно)'
            aria-label='Опишите задачу своими словами (необязательно)'
            block
            minRows={2}
            maxLength={2000}
            value={description}
            onChange={(_, { value }) => setDescription(value)}
          />
          <div className='sc-row'>
            <Button view='secondary' size={40} disabled={description.trim().length < 3} loading={parse.isPending} onClick={understand}>
              Разобрать описание
            </Button>
            {parse.data && (
              <span className='sc-muted sc-small'>
                {parse.data.purpose || parse.data.amount || parse.data.termMonths
                  ? `Заполнили: ${[parse.data.purposeTitle, parse.data.amount ? formatMoney(parse.data.amount) : null, parse.data.termMonths ? formatMonths(parse.data.termMonths) : null].filter(Boolean).join(', ')}`
                  : 'Не получилось понять задачу — выберите цель и сумму ниже'}
              </span>
            )}
            {parse.data && <AiNote source={parse.data.source} model={null} role='client' />}
          </div>
          {parse.error && <ErrorPlate error={parse.error} />}
        </Card>

        <Card title='2. Сколько и на какой срок?'>
          <div className='sc-grid sc-grid--2'>
            <MoneyField label='Сумма' value={amount} onChange={setAmount} hint='До 500 млн ₽. Например: 1 500 000 или 1,5 млн' />
            <Select
              label='Срок'
              block
              options={TERMS.map((t) => ({ key: String(t), content: formatMonths(t) }))}
              selected={String(term)}
              onChange={({ selected }) => selected && setTerm(Number(selected.key))}
            />
          </div>
          {amount != null && amount > 500_000_000 && <p role='alert'>Максимальная сумма запроса — 500 млн ₽.</p>}
          <div className='sc-row'>
            <Button view='accent' disabled={!canSearch} loading={recommend.isPending} onClick={search}>
              Подобрать
            </Button>
            {!purpose && <span className='sc-muted'>Выберите цель, чтобы подобрать продукты</span>}
          </div>
        </Card>

        {recommend.error && <ErrorPlate error={recommend.error} />}
        {createDraft.error && <ErrorPlate error={createDraft.error} title='Не удалось создать заявку' />}

        {recommend.data && !recommendationsCurrent && !recommend.isPending && (
          <Plate view='attention' title='Условия изменились'>Подберите продукты заново, чтобы получить актуальный расчёт.</Plate>
        )}
        {recommend.data && recommendationsCurrent && (
          <Card title='3. Подходящие продукты'>
            {recommend.data.items.length === 0 && (
              <Plate view='attention' title='Подходящих продуктов нет'>
                Попробуйте другую цель или измените сумму и срок.
              </Plate>
            )}
            <div className='sc-stack'>
              {recommend.data.items.map((r) => (
                <article key={r.product.code} className={`sc-offer ${r.recommended ? 'sc-offer--best' : ''} ${r.available ? '' : 'sc-offer--off'}`}>
                  <div className='sc-offer__head'>
                    <div>
                      {r.recommended && <span className='sc-offer__badge'>Рекомендуем</span>}
                      <Typography.Title tag='h3' view='xsmall' font='system' weight='bold'>
                        {r.product.name}
                      </Typography.Title>
                      <Typography.Text view='primary-small' color='secondary'>
                        {r.product.tagline}
                      </Typography.Text>
                    </div>
                    <div className='sc-offer__payment'>
                      <span className='sc-muted'>
                        {r.product.repayment === 'INTEREST_ONLY' ? 'Проценты в месяц' : 'Платёж в месяц'}
                      </span>
                      <strong>{formatMoney(r.monthlyPayment)}</strong>
                      <span className='sc-muted'>ставка от {r.product.rateFrom}%</span>
                    </div>
                  </div>
                  <div className='sc-offer__terms'>
                    <span>{formatMoney(r.amount)}</span>
                    <span>{formatMonths(r.termMonths)}</span>
                    <span>переплата ≈ {formatMoney(r.overpayment)}</span>
                  </div>
                  <ul className='sc-checklist'>
                    {r.reasons.map((x) => (
                      <li key={x} className='sc-checklist__ok'>
                        {x}
                      </li>
                    ))}
                    {r.warnings.map((x) => (
                      <li key={x} className='sc-checklist__warn'>
                        {x}
                      </li>
                    ))}
                  </ul>
                  {r.unavailableReason && (
                    <Plate view='attention' title='Сейчас недоступен'>
                      {r.unavailableReason}
                    </Plate>
                  )}
                  <div className='sc-row'>
                    <Button
                      view={r.recommended ? 'accent' : 'secondary'}
                      disabled={!r.available || createDraft.isPending}
                      loading={createDraft.isPending && createDraft.variables?.productCode === r.product.code}
                      onClick={() => apply(r)}
                    >
                      Оформить заявку
                    </Button>
                  </div>
                </article>
              ))}
            </div>
          </Card>
        )}
      </div>
    </Page></div>
  );
}
