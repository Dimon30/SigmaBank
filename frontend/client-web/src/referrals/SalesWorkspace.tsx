import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDateTime, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Link } from 'react-router';
import { CreateReferral } from './CreateReferral';
import { useReferrals, type Referral, type ReferralPortfolio } from './api';

import { formatCommission, referralNumber, stages, tariffText } from './presentation';

export const programs: Record<ReferralPortfolio['program'], string> = {
  INTERNAL: 'Сотрудник банка', EXTERNAL: 'Внешний партнёр',
};

function Reward({ item }: { item: Referral }) {
  if (item.rewardStatus === 'ACCRUED' && item.rewardRub != null) return <>Начислено {formatCommission(item.rewardRub)}</>;
  if (item.rewardStatus === 'CANCELLED') return <>Начисление отменено</>;
  return <>{tariffText(item)}. Начисление при заключении договора.</>;
}

function Portfolio({ data }: { data: ReferralPortfolio }) {
  return <Card title='Мои приглашения'>
    {data.items.length ? <ul className='referral-list'>{data.items.map((item) => <li key={item.id}>
      <strong>Приглашение № {referralNumber(item.id)}</strong>
      <div>{formatDateTime(item.createdAt)}</div>
      <div className='sc-facts'>
        <Fact label='Статус'>{stages[item.stage].title}</Fact>
        <Fact label='Следующий шаг'>{stages[item.stage].next}</Fact>
        <Fact label='Вознаграждение'><Reward item={item} /></Fact>
        {item.stage === 'INVITED' && <Fact label='Ссылка действует до'>{formatDateTime(item.expiresAt)}</Fact>}
      </div>
    </li>)}</ul> : <p>У вас пока нет приглашений. Создайте ссылку для первого клиента.</p>}
  </Card>;
}

export function SalesWorkspace() {
  const { user, logout } = useAuth();
  const portfolio = useReferrals();
  return <>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title='Привлечение клиентов' subtitle={portfolio.data && programs[portfolio.data.program]}
      actions={<Button size={40} view='secondary' loading={portfolio.isFetching} onClick={() => void portfolio.refetch()}>Обновить</Button>}>
      <div className='sc-grid sc-grid--2'>
        <CreateReferral portfolio={portfolio.data} />
        <div className='sc-stack'>
          {portfolio.isPending && <Loading />}
          {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить приглашения' />}
          {portfolio.data && <Portfolio data={portfolio.data} />}
        </div>
      </div>
    </Page>
  </>;
}
