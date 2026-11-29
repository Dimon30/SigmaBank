import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { useNavigate } from 'react-router';
import { Card, ErrorPlate, Fact, formatDate, formatMoney, formatMonths, useFormDraft, useAuth, type ApplicationView } from '@smartcredit/shared';
import { useAcceptOffer, useAnswerInfo, useDeclineOffer } from '../api';
import { trackProductEvent } from '../analytics';
import { DocumentList, DocumentUpload } from './Documents';

/** Причины решения без повтора основного текста (у решения специалиста они совпадают). */
const reasonsOf = (app: ApplicationView) => app.decision?.reasons.filter((r) => r !== app.decision?.message) ?? [];

/** Предложение банка: условия, чем отличаются от запроса, почему так — и действия клиента. */
export function OfferCard({ app }: { app: ApplicationView }) {
  const offer = app.offer;
  if (!offer) return null;
  const active = offer.presentation.canAccept;
  const counter = offer.presentation.isCounterOffer;

  return (
    <Card className={`sc-offer-card ${counter ? 'sc-offer-card--counter' : ''}`}>
      <OfferHeader app={app} offer={offer} active={active} counter={counter} />
      {offer.presentation.expired && <Plate view='attention' title='Срок действия предложения истёк'>Принять его уже нельзя. Подберите кредит заново.</Plate>}
      <OfferTerms offer={offer} />
      <OfferReasons app={app} counter={counter} />
      <OfferActions appId={app.id} canAccept={offer.presentation.canAccept} canDecline={offer.presentation.canDecline} />
    </Card>
  );
}

type Offer = NonNullable<ApplicationView['offer']>;

function OfferHeader({ app, offer, active, counter }: { app: ApplicationView; offer: Offer; active: boolean; counter: boolean }) {
  return (
    <>
      <div className='sc-card__head'>
        <Typography.Title tag='h2' view='small' font='system' weight='bold'>
          {active ? (counter ? 'Банк предлагает другие условия' : 'Кредит одобрен') : 'Условия кредита'}
        </Typography.Title>
        {active && <span className='sc-muted'>Предложение действует до {formatDate(offer.expiresAt)}</span>}
      </div>
      {app.decision && active && (
        <Typography.Text view='primary-medium' tag='p'>
          {app.decision.message}
        </Typography.Text>
      )}
    </>
  );
}

function OfferTerms({ offer }: { offer: Offer }) {
  return (
    <>
      <div className='sc-offer-terms'>
        <Fact label='Сумма'>{formatMoney(offer.amount)}</Fact>
        <Fact label='Срок'>{formatMonths(offer.termMonths)}</Fact>
        <Fact label='Ставка'>{offer.rate}% годовых</Fact>
        <Fact label='Платёж в месяц'>{formatMoney(offer.monthlyPayment)}</Fact>
        <Fact label='Переплата'>{formatMoney(offer.overpayment)}</Fact>
        <Fact label='Продукт'>{offer.productName}</Fact>
      </div>
      {offer.changes.length > 0 && (
        <Plate view='attention' title='Что изменилось по сравнению с заявкой'>
          <ul className='sc-plain-list'>
            {offer.changes.map((c) => (
              <li key={c}>{c}</li>
            ))}
          </ul>
        </Plate>
      )}
    </>
  );
}

function OfferReasons({ app, counter }: { app: ApplicationView; counter: boolean }) {
  const reasons = reasonsOf(app);
  if (reasons.length === 0) return null;
  return (
    <div>
      <Typography.Text view='primary-medium' weight='medium' tag='div'>
        Почему такое решение
      </Typography.Text>
      <ul className='sc-checklist'>
        {reasons.map((r) => (
          <li key={r} className={counter ? 'sc-checklist__warn' : 'sc-checklist__ok'}>
            {r}
          </li>
        ))}
      </ul>
    </div>
  );
}

function OfferActions({ appId, canAccept, canDecline }: { appId: string; canAccept: boolean; canDecline: boolean }) {
  const { token } = useAuth();
  const [showDecline, setShowDecline] = useState(false);
  const { values: { reason }, setField, clear } = useFormDraft('offer-decline:' + appId, { reason: '' });
  const setReason = (value: string) => setField('reason', value);
  const accept = useAcceptOffer(appId);
  const decline = useDeclineOffer(appId);
  return (
    <>
      {(canAccept || canDecline) && (
        <div className='sc-row'>
          {canAccept && <Button view='accent' loading={accept.isPending} disabled={decline.isPending} onClick={() => accept.mutate()}>
            Принять предложение
          </Button>}
          {canDecline && <Button
            view='secondary'
            loading={decline.isPending}
            disabled={accept.isPending}
            onClick={() => setShowDecline(true)}
          >
            Отказаться
          </Button>}
        </div>
      )}
      {canDecline && showDecline && (
        <div className='sc-stack'>
          <Plate view='attention' title='Отказаться от предложения?'>Заявка будет закрыта. Причину можно не указывать.</Plate>
          <label className='sc-muted' htmlFor={`decline-reason-${appId}`}>Что не подошло?</label>
          <select className='sc-decline-reason' id={`decline-reason-${appId}`} value={reason} onChange={(e) => setReason(e.target.value)}>
            <option value=''>Не указывать</option>
            <option value='amount'>Сумма</option>
            <option value='rate'>Ставка</option>
            <option value='term'>Срок</option>
            <option value='no_need'>Деньги уже не нужны</option>
            <option value='other'>Другое</option>
          </select>
          <div className='sc-row'>
            <Button view='secondary' onClick={() => setShowDecline(false)}>Вернуться</Button>
            <Button view='accent' loading={decline.isPending} onClick={() => decline.mutate(undefined, {
              onSuccess: () => { clear(); if (reason) trackProductEvent(token, 'OFFER_DECLINE_REASON', appId, reason); },
            })}>Закрыть заявку</Button>
          </div>
        </div>
      )}
      {accept.error && <ErrorPlate error={accept.error} />}
      {decline.error && <ErrorPlate error={decline.error} />}
    </>
  );
}

/** Запрос банка: вопрос, нужные документы и ответ клиента — без звонков и писем. */
export function InfoRequestCard({ app }: { app: ApplicationView }) {
  const request = app.infoRequest;
  if (!request) return null;
  const open = request.response.open;

  return (
    <Card className='sc-request-card'>
      <Typography.Title tag='h2' view='small' font='system' weight='bold'>
        {open ? 'Банку нужны данные' : 'Вы ответили на запрос банка'}
      </Typography.Title>
      <Typography.Text view='primary-medium' tag='p'>
        {request.fromSpecialist ? 'Вопрос специалиста: ' : ''}
        {request.question}
      </Typography.Text>
      {request.requiredDocuments.length > 0 && (
        <Plate view='common' title='Какие документы подойдут'>
          <ul className='sc-plain-list'>
            {request.requiredDocuments.map((d) => (
              <li key={d}>{d}</li>
            ))}
          </ul>
        </Plate>
      )}
      {open ? (
        <InfoResponseForm app={app} request={request} />
      ) : (
        request.answer && (
          <Typography.Text view='primary-medium' color='secondary' tag='p'>
            Ваш ответ: {request.answer}
          </Typography.Text>
        )
      )}
    </Card>
  );
}

function InfoResponseForm({ app, request }: { app: ApplicationView; request: NonNullable<ApplicationView['infoRequest']> }) {
  const answer = useAnswerInfo(app.id);
  const { values: { text }, setField, clear } = useFormDraft(`info-response:${app.id}:${request.id}`, { text: '' });
  const setText = (value: string) => setField('text', value);
  // Сервер определяет документы, которые могут быть ответом на этот запрос.
  const attachedCount = request.response.attachedDocumentCount;

  return (
    <>
      <DocumentUpload appId={app.id} />
      <DocumentList app={app} />
      <Textarea
        label={attachedCount > 0 ? 'Комментарий (необязательно)' : 'Ваш ответ'}
        aria-label={attachedCount > 0 ? 'Комментарий (необязательно)' : 'Ваш ответ'}
        block
        minRows={3}
        maxLength={request.response.maxAnswerLength}
        value={text}
        onChange={(_, { value }) => setText(value)}
      />
      <div className='sc-row'>
        <Button
          view='accent'
          disabled={text.trim().length < request.response.minAnswerLength && attachedCount === 0}
          loading={answer.isPending}
          onClick={() => answer.mutate(text, { onSuccess: clear })}
        >
          {attachedCount > 0 ? 'Отправить документы' : 'Отправить ответ'}
        </Button>
        <span className='sc-muted'>После ответа заявка снова пройдёт проверку автоматически</span>
      </div>
      {answer.error && <ErrorPlate error={answer.error} />}
    </>
  );
}

/** Отказ: причины простыми словами и что можно сделать дальше. */
export function RejectionCard({ app }: { app: ApplicationView }) {
  const navigate = useNavigate();
  if (app.status !== 'REJECTED' || !app.decision) return null;
  return (
    <Card className='sc-reject-card'>
      <Typography.Title tag='h2' view='small' font='system' weight='bold'>
        Сейчас банк не может выдать кредит
      </Typography.Title>
      <Typography.Text view='primary-medium' tag='p'>
        {app.decision.message.replace('Причины и что можно сделать — ниже и в ленте.', 'Причины отказа указаны ниже.')}
      </Typography.Text>
      <ul className='sc-checklist'>
        {reasonsOf(app).map((r) => (
          <li key={r} className='sc-checklist__warn'>
            {r}
          </li>
        ))}
      </ul>
      <div className='sc-row'>
        <Button view='secondary' onClick={() => navigate('/credit')}>
          Подобрать другой продукт
        </Button>
      </div>
    </Card>
  );
}
