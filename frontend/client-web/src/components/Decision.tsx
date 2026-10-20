import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { useNavigate } from 'react-router';
import { Card, ErrorPlate, Fact, formatDate, formatMoney, formatMonths, type ApplicationView } from '@smartcredit/shared';
import { useAcceptOffer, useAnswerInfo, useDeclineOffer } from '../api';
import { DocumentList, DocumentUpload } from './Documents';

/** Причины решения без повтора основного текста (у решения специалиста они совпадают). */
const reasonsOf = (app: ApplicationView) => app.decision?.reasons.filter((r) => r !== app.decision?.message) ?? [];

/** Предложение банка: условия, чем отличаются от запроса, почему так — и действия клиента. */
export function OfferCard({ app }: { app: ApplicationView }) {
  const accept = useAcceptOffer(app.id);
  const decline = useDeclineOffer(app.id);
  const offer = app.offer;
  if (!offer) return null;
  const active = offer.state === 'ACTIVE' && (app.status === 'APPROVED' || app.status === 'COUNTER_OFFER');
  const counter = app.status === 'COUNTER_OFFER' || offer.changes.some((c) => !c.startsWith('Ставка'));

  return (
    <Card className={`sc-offer-card ${counter ? 'sc-offer-card--counter' : ''}`}>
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
      {reasonsOf(app).length > 0 && (
        <div>
          <Typography.Text view='primary-medium' weight='medium' tag='div'>
            Почему такое решение
          </Typography.Text>
          <ul className='sc-checklist'>
            {reasonsOf(app).map((r) => (
              <li key={r} className={counter ? 'sc-checklist__warn' : 'sc-checklist__ok'}>
                {r}
              </li>
            ))}
          </ul>
        </div>
      )}
      {active && (
        <div className='sc-row'>
          <Button view='accent' loading={accept.isPending} disabled={decline.isPending} onClick={() => accept.mutate()}>
            Принять предложение
          </Button>
          <Button
            view='secondary'
            loading={decline.isPending}
            disabled={accept.isPending}
            onClick={() => {
              if (window.confirm('Отказаться от предложения? Заявка будет закрыта.')) decline.mutate();
            }}
          >
            Отказаться
          </Button>
        </div>
      )}
      {accept.error && <ErrorPlate error={accept.error} />}
      {decline.error && <ErrorPlate error={decline.error} />}
    </Card>
  );
}

/** Запрос банка: вопрос, нужные документы и ответ клиента — без звонков и писем. */
export function InfoRequestCard({ app }: { app: ApplicationView }) {
  const answer = useAnswerInfo(app.id);
  const [text, setText] = useState('');
  const request = app.infoRequest;
  if (!request) return null;
  const open = app.status === 'INFO_REQUESTED' && request.state === 'OPEN';
  // Документы, приложенные уже после запроса, — сами по себе ответ
  const attached = app.documents.filter((d) => Date.parse(d.uploadedAt) >= Date.parse(request.createdAt));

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
        <>
          <DocumentUpload appId={app.id} />
          <DocumentList app={app} />
          <Textarea
            label={attached.length > 0 ? 'Комментарий (необязательно)' : 'Ваш ответ'}
            block
            minRows={3}
            maxLength={2000}
            value={text}
            onChange={(_, { value }) => setText(value)}
          />
          <div className='sc-row'>
            <Button
              view='accent'
              disabled={text.trim().length < 2 && attached.length === 0}
              loading={answer.isPending}
              onClick={() => answer.mutate(text)}
            >
              {attached.length > 0 ? 'Отправить документы' : 'Отправить ответ'}
            </Button>
            <span className='sc-muted'>После ответа заявка снова пройдёт проверку автоматически</span>
          </div>
          {answer.error && <ErrorPlate error={answer.error} />}
        </>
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
        {app.decision.message}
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
        <Button view='text' onClick={() => navigate('/')}>
          Что можно сделать — в ленте
        </Button>
      </div>
    </Card>
  );
}
