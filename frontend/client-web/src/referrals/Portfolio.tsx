import { Card, Fact, formatDateTime } from '@smartcredit/shared';
import type { Referral, ReferralPortfolio } from './api';
import { isDirectOrderPayment } from './analytics';
import { formatCommission, referralNumber, stages, tariffText } from './presentation';

function Reward({ item }: { item: Referral }) {
  if (item.rewardStatus === 'ACCRUED' && item.rewardRub != null) return <>Начислено {formatCommission(item.rewardRub)}</>;
  if (item.rewardStatus === 'ACCRUED') return <>Начислено · сумма уточняется</>;
  if (isDirectOrderPayment(item)) return <>При прямой оплате комиссия не начисляется.</>;
  if (item.rewardStatus === 'CANCELLED') return <>Начисление отменено</>;
  return <>{tariffText(item)}. Начисление при заключении договора.</>;
}

export function Portfolio({ data }: { data: ReferralPortfolio }) {
  if (data.items.length === 0) return null;
  return <Card title='Другие сделки' aside={<span className='sales-count'>{data.items.length}</span>}>
    <ul className='referral-list'>{data.items.map((item) => <li key={item.id}>
      <div className='sales-deal-heading'><strong>Сделка № {referralNumber(item.id)}</strong>
        <span className={'sales-stage sales-stage--' + (item.orderPaid ? 'issued' : item.stage.toLowerCase())}>
          {item.orderPaid ? 'Заказ оплачен' : stages[item.stage].title}</span></div>
      <div className='sales-caption'>Создана {formatDateTime(item.createdAt)}</div>
      <div className='sc-facts'>
        {item.orderPaid && !isDirectOrderPayment(item) && <Fact label='Банковский этап'>{stages[item.stage].title}</Fact>}
        <Fact label='Следующий шаг'>{item.orderPaid ? 'Продавец выполняет заказ.' : stages[item.stage].next}</Fact>
        <Fact label='Вознаграждение'><Reward item={item} /></Fact>
        {!item.orderPaid && item.stage === 'INVITED' && <Fact label='Оформление доступно до'>{formatDateTime(item.expiresAt)}</Fact>}
      </div>
    </li>)}</ul>
  </Card>;
}
