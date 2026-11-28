import { Button } from '@alfalab/core-components-button';
import { useState } from 'react';
import { Card, Fact, formatDateTime, formatMoney } from '@smartcredit/shared';
import type { Order } from './api';
import './orders.css';

export function OrderSummary({ order, agentName, showDeadline = false }: {
  order: Order; agentName?: string; showDeadline?: boolean;
}) {
  return <Card title={'Заказ № ' + order.number}>
    <div className='sc-stack'>
      <div>{order.merchantName}</div>
      {order.source === 'AGENT' && agentName && <div>Вас приглашает {agentName}</div>}
      <ul className='order-items'>{order.items.map((item) => <li key={item.sku}>
        <div><strong>{item.name}</strong><small>{item.quantity} шт. × {formatMoney(item.unitPriceRub)}</small></div>
        <strong>{formatMoney(item.quantity * item.unitPriceRub)}</strong>
      </li>)}</ul>
      <div className='order-total'><span>Итого по заказу</span><strong>{formatMoney(order.totalRub)}</strong></div>
      {showDeadline && <div className='sc-muted'>
        {order.source === 'SHOP' ? 'Начать оформление заказа по этой цене можно до ' : 'Приглашение действительно до '}
        <time dateTime={order.expiresAt}>{formatDateTime(order.expiresAt)}</time>
      </div>}
    </div>
  </Card>;
}

function InvoiceCopy({ order }: { order: Order }) {
  const [feedback, setFeedback] = useState<'copied' | 'manual' | null>(null);
  const details = [
    'Учебные реквизиты SigmaBank',
    'Получатель: ' + order.merchantName,
    'Сумма: ' + formatMoney(order.totalRub),
    'Банк получателя: ' + order.paymentBank,
    'БИК: ' + order.paymentBic,
    'Расчётный счёт: ' + order.paymentAccount,
    'Назначение платежа: ' + order.paymentReference,
  ].join('\n');
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(details);
      setFeedback('copied');
    } catch {
      setFeedback('manual');
    }
  };
  return <div className='sc-stack'>
    <div><Button size={40} view='secondary' onClick={() => void copy()}>Скопировать реквизиты</Button></div>
    <span role='status'>{feedback === 'copied' ? 'Реквизиты скопированы' :
      feedback === 'manual' ? 'Браузер ограничил копирование. Выберите текст ниже и скопируйте вручную.' : ''}</span>
    {feedback === 'manual' && <label className='order-field'>Реквизиты для копирования
      <textarea className='order-choice order-url' readOnly rows={7} value={details} onFocus={(e) => e.target.select()} />
    </label>}
  </div>;
}

export function OrderInvoice({ order }: { order: Order }) {
  const paid = order.paymentStatus === 'PAID';
  return <Card title={paid ? 'Магазин получил оплату' : 'Счёт на оплату'}>
    <div className='sc-stack'>
      <div className='sc-facts'>
        <Fact label='Получатель'>{order.merchantName}</Fact>
        <Fact label={paid ? 'Получено магазином' : 'Сумма к оплате по счёту'}>{formatMoney(order.totalRub)}</Fact>
        <Fact label='Назначение платежа'>{order.paymentReference}</Fact>
        {!paid && <>
          <Fact label='Банк получателя'>{order.paymentBank}</Fact>
          <Fact label='Расчётный счёт'>{order.paymentAccount}</Fact>
          <Fact label='БИК'>{order.paymentBic}</Fact>
        </>}
      </div>
      <p>{paid ? 'Поступление подтверждено продавцом. За исполнением заказа обратитесь в магазин.' :
        'Это учебные реквизиты. В тестовой версии поступление денег подтверждает продавец в кабинете агента. Реальный перевод не требуется.'}</p>
      {!paid && <InvoiceCopy key={order.id} order={order} />}
    </div>
  </Card>;
}
