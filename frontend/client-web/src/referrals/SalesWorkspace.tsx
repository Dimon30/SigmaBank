import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDateTime, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Link } from 'react-router';
import { CreateReferral } from './CreateReferral';
import { AgentDrafts } from '../inPerson/AgentDrafts';
import { InPersonComposer } from '../inPerson/InPersonComposer';
import { useAgentDrafts } from '../inPerson/api';
import { AgentComposer, AgentOrders } from '../orderCheckout/AgentOrders';
import { useSalesOrders } from '../orderCheckout/api';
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
  const orders = useSalesOrders();
  const drafts = useAgentDrafts();
  const visiblePortfolio = portfolio.isSuccess ? portfolio.data : undefined;
  const knownIds = new Set([...(orders.data ?? []), ...(drafts.data ?? [])].map(item => item.id));
  const ordinary = visiblePortfolio && orders.isSuccess && drafts.isSuccess && {
    ...visiblePortfolio, items: visiblePortfolio.items.filter((item) => !knownIds.has(item.id)),
  };
  const refresh = () => { void portfolio.refetch(); void orders.refetch(); void drafts.refetch(); };
  return <>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title='Привлечение клиентов' subtitle={visiblePortfolio && programs[visiblePortfolio.program]}
      actions={<Button size={40} view='secondary' loading={portfolio.isFetching || orders.isFetching || drafts.isFetching} onClick={refresh}>Обновить</Button>}>
      <div key={user?.id + ':' + user?.companyId} className='sc-grid sc-grid--2'>
        <div className='sc-stack'>
          <InPersonComposer />
          {drafts.isPending && <Loading text='Загружаем очные черновики…' />}
          {drafts.error && <ErrorPlate error={drafts.error} title='Не удалось обновить очные черновики' />}
          {drafts.isSuccess && <AgentDrafts drafts={drafts.data} referrals={visiblePortfolio?.items} />}
          {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
          {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
          {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить банковские этапы' />}
          {orders.isSuccess && <AgentOrders orders={orders.data} referrals={visiblePortfolio?.items} />}
          {ordinary && <Portfolio data={ordinary} />}
        </div>
        <div className='sc-stack'>
          <AgentComposer portfolio={visiblePortfolio} />
          <CreateReferral portfolio={visiblePortfolio} />
        </div>
      </div>
    </Page>
  </>;
}
