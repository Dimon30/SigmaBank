import { Card, Fact, formatDateTime } from '@smartcredit/shared';
import type { ReferralPortfolio } from './api';
import { referralNumber, rewardText, stages } from './presentation';

export function Portfolio({ data }: { data: ReferralPortfolio }) {
  if (data.items.length === 0) return null;
  return <Card title='Другие сделки' aside={<span className='sales-count'>{data.items.length}</span>}>
    <ul className='referral-list'>{data.items.map((item) => <li key={item.id}>
      <div className='sales-deal-heading'><strong>Сделка № {referralNumber(item.id)}</strong>
        <span className={'sales-stage sales-stage--' + (item.orderPaid ? 'issued' : item.stage.toLowerCase())}>
          {item.orderPaid ? 'Заказ оплачен' : stages[item.stage].title}</span></div>
      <div className='sales-caption'>Создана {formatDateTime(item.createdAt)}</div>
      <div className='sc-facts'>
        {item.orderPaid && <Fact label='Банковский этап'>{stages[item.stage].title}</Fact>}
        <Fact label='Следующий шаг'>{item.orderPaid ? 'Продавец выполняет заказ.' : stages[item.stage].next}</Fact>
        <Fact label='Вознаграждение'>{rewardText(item)}</Fact>
        {!item.orderPaid && item.stage === 'INVITED' && <Fact label='Оформление доступно до'>{formatDateTime(item.expiresAt)}</Fact>}
      </div>
    </li>)}</ul>
  </Card>;
}
