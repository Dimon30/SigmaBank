import { Card, Fact, formatDateTime } from '@smartcredit/shared';
import type { Referral, ReferralPortfolio } from './api';
import { formatCommission, referralNumber, stages, tariffText } from './presentation';

function Reward({ item }: { item: Referral }) {
  if (item.rewardStatus === 'ACCRUED' && item.rewardRub != null) return <>Начислено {formatCommission(item.rewardRub)}</>;
  if (item.rewardStatus === 'ACCRUED') return <>Начислено · сумма уточняется</>;
  if (item.rewardStatus === 'CANCELLED') return <>Начисление отменено</>;
  return <>{tariffText(item)}. Начисление при заключении договора.</>;
}

export function Portfolio({ data }: { data: ReferralPortfolio }) {
  return <Card title='Мои приглашения' aside={<span className='sales-count'>{data.items.length}</span>}>
    {data.items.length ? <ul className='referral-list'>{data.items.map((item) => <li key={item.id}>
      <div className='sales-deal-heading'><strong>Приглашение № {referralNumber(item.id)}</strong>
        <span className={'sales-stage sales-stage--' + item.stage.toLowerCase()}>{stages[item.stage].title}</span></div>
      <div className='sales-caption'>Создано {formatDateTime(item.createdAt)}</div>
      <div className='sc-facts'>
        <Fact label='Следующий шаг'>{stages[item.stage].next}</Fact>
        <Fact label='Вознаграждение'><Reward item={item} /></Fact>
        {item.stage === 'INVITED' && <Fact label='Ссылка действует до'>{formatDateTime(item.expiresAt)}</Fact>}
      </div>
    </li>)}</ul> : <p className='sc-muted'>Приглашений нет. Создайте ссылку для клиента или измените фильтры.</p>}
  </Card>;
}
