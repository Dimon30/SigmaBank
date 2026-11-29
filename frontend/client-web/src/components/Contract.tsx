import { Button } from '@alfalab/core-components-button';
import { PasswordInput } from '@alfalab/core-components-password-input';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { Card, ErrorPlate, Fact, formatDate, formatDateTime, formatMoney, formatMonths, type ApplicationView } from '@smartcredit/shared';
import { useSign, useSigningStatus } from '../api';

/** Подписание договора простой электронной подписью: ключ — пароль от кабинета, без SMS и визита в банк. */
export function SignCard({ app }: { app: ApplicationView }) {
  const sign = useSign(app.id);
  const [password, setPassword] = useState('');
  const signing = useSigningStatus(app.id, Boolean(app.offer?.presentation.canSign));
  const pending = signing.data?.state === 'PENDING' || signing.data?.state === 'RUNNING';
  if (!app.offer?.presentation.canSign) return null;
  const o = app.offer;
  return (
    <Card className='sc-sign-card'>
      <Typography.Title tag='h2' view='small' font='system' weight='bold'>
        Подпишите кредитный договор
      </Typography.Title>
      <div className='sc-offer-terms'>
        <Fact label='Сумма'>{formatMoney(o.amount)}</Fact>
        <Fact label='Срок'>{formatMonths(o.termMonths)}</Fact>
        <Fact label='Ставка'>{o.rate}% годовых</Fact>
        <Fact label='Платёж в месяц'>{formatMoney(o.monthlyPayment)}</Fact>
      </div>
      <Typography.Text view='primary-small' color='secondary' tag='p'>
        Договор подписывается простой электронной подписью (Федеральный закон № 63-ФЗ, ст. 9): ключом служит ваш пароль
        от кабинета. Банк сохранит хеш документа, поэтому его нельзя будет незаметно изменить.
      </Typography.Text>
      {signing.error && <ErrorPlate error={signing.error} title='Не удалось обновить статус подписания' />}
      {pending && <Plate view='common' title='Подписываем договор'>Запрос принят. Результат появится здесь автоматически.</Plate>}
      {signing.data?.state === 'FAILED' && <Plate view='negative' title='Не удалось подписать договор'>Попробуйте ещё раз. Подтверждённые условия сохранены.</Plate>}
      <div className='sc-sign-row'>
        <PasswordInput label='Пароль от кабинета' value={password} onChange={(_, { value }) => setPassword(value)} />
        <Button view='accent' disabled={!password || pending} loading={sign.isPending || pending} onClick={() => sign.mutate(password)}>
          Подписать договор
        </Button>
      </div>
      <Typography.Text view='primary-small' color='secondary'>
        В демо-режиме пароль — demo1234.
      </Typography.Text>
      {sign.error && <ErrorPlate error={sign.error} title='Договор не подписан' />}
    </Card>
  );
}

/** Договор и выдача: номер, подпись, счета и график платежей. */
export function ContractCard({ app }: { app: ApplicationView }) {
  const [all, setAll] = useState(false);
  const c = app.contract;
  if (!c) return null;
  const rows = all ? c.schedule : c.schedule.slice(0, 6);
  return (
    <Card title={`Кредитный договор ${c.number}`}>
      <div className='sc-facts'>
        <Fact label='Подписан'>{formatDateTime(c.signedAt)}</Fact>
        <Fact label='Подпись'>
          {c.signatureMethod}, {c.signatureId}
        </Fact>
        <Fact label='Хеш документа (SHA-256)'>
          <span className='sc-mono'>{c.documentHash.slice(0, 16)}…</span>
        </Fact>
        {c.disbursedAt && <Fact label='Деньги зачислены'>{formatDateTime(c.disbursedAt)}</Fact>}
        {c.settlementAccount && <Fact label='Расчётный счёт'>{c.settlementAccount}</Fact>}
        {c.loanAccount && <Fact label='Ссудный счёт'>{c.loanAccount}</Fact>}
      </div>
      {!c.disbursedAt && (
        <Plate view='common' title='Выдаём кредит'>
          Договор подписан. Деньги поступят на расчётный счёт в течение нескольких минут — экран обновится сам.
        </Plate>
      )}
      {c.schedule.length > 0 && (
        <>
          <Typography.Text view='primary-medium' weight='medium' tag='div'>
            График платежей
          </Typography.Text>
          <table className='sc-table'>
            <thead>
              <tr>
                <th>№</th>
                <th>Дата</th>
                <th>Платёж</th>
                <th>Основной долг</th>
                <th>Проценты</th>
                <th>Остаток</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.month}>
                  <td>{r.month}</td>
                  <td>{formatDate(r.date)}</td>
                  <td>{formatMoney(r.payment)}</td>
                  <td>{formatMoney(r.principal)}</td>
                  <td>{formatMoney(r.interest)}</td>
                  <td>{formatMoney(r.balance)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {c.schedule.length > 6 && (
            <div className='sc-row'>
              <Button view='text' size={32} onClick={() => setAll(!all)}>
                {all ? 'Свернуть' : `Показать все ${c.schedule.length} платежей`}
              </Button>
            </div>
          )}
        </>
      )}
    </Card>
  );
}
