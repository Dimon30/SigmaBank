import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDateTime, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Activity } from 'react';
import { Link, useSearchParams } from 'react-router';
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
  const [params] = useSearchParams();
  const section = params.get('section');
  const showDrafts = section === 'drafts';
  const showShop = section === 'shop';
  const showInvitations = section === 'invitations';
  const showMeeting = !showDrafts && !showShop && !showInvitations;
  const needsDrafts = showDrafts || showInvitations;
  const needsOrders = showShop || showInvitations;
  const drafts = useAgentDrafts(needsDrafts);
  const orders = useSalesOrders(needsOrders);
  const needsPortfolio = needsOrders || (showDrafts && drafts.isSuccess && drafts.data.some(draft => draft.status === 'ACCEPTED'));
  const portfolio = useReferrals(needsPortfolio);
  const visiblePortfolio = portfolio.isSuccess ? portfolio.data : undefined;
  const knownIds = new Set([...(orders.data ?? []), ...(drafts.data ?? [])].map(item => item.id));
  const ordinary = visiblePortfolio && orders.isSuccess && drafts.isSuccess && {
    ...visiblePortfolio, items: visiblePortfolio.items.filter((item) => !knownIds.has(item.id)),
  };
  const refreshing = (needsPortfolio && portfolio.isFetching) || (needsOrders && orders.isFetching) || (needsDrafts && drafts.isFetching);
  const refresh = () => {
    if (needsPortfolio) void portfolio.refetch();
    if (needsOrders) void orders.refetch();
    if (needsDrafts) void drafts.refetch();
  };
  return <>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title='Привлечение клиентов' subtitle={!showMeeting && visiblePortfolio && programs[visiblePortfolio.program]}
      actions={!showMeeting && <Button size={40} view='secondary' loading={refreshing} onClick={refresh}>Обновить</Button>}>
      <nav className='agent-sections' aria-label='Разделы кабинета агента'>
        <Link to='/sales' aria-current={showMeeting ? 'page' : undefined}>Очная встреча</Link>
        <Link to='/sales?section=drafts' aria-current={showDrafts ? 'page' : undefined}>Очные черновики</Link>
        <Link to='/sales?section=shop' aria-current={showShop ? 'page' : undefined}>Заказы магазина</Link>
        <Link to='/sales?section=invitations' aria-current={showInvitations ? 'page' : undefined}>Приглашения</Link>
      </nav>
      <div key={user?.id + ':' + user?.companyId}>
        <Activity mode={showMeeting ? 'visible' : 'hidden'}>
          <div className='agent-meeting'><InPersonComposer /></div>
        </Activity>
        {showDrafts && <div className='sc-stack'>
          {drafts.isPending && <Loading text='Загружаем очные черновики…' />}
          {drafts.error && <ErrorPlate error={drafts.error} title='Не удалось обновить очные черновики' />}
          {drafts.isSuccess && <AgentDrafts drafts={drafts.data} referrals={visiblePortfolio?.items} />}
          {needsPortfolio && portfolio.error &&
            <ErrorPlate error={portfolio.error} title='Не удалось обновить банковские этапы' />}
        </div>}
        <Activity mode={showShop ? 'visible' : 'hidden'}>
          <div className='agent-section-grid'>
            <AgentComposer portfolio={visiblePortfolio} />
            <div className='sc-stack'>
              {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
              {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
              {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить банковские этапы' />}
              {showShop && orders.isSuccess && <AgentOrders orders={orders.data} referrals={visiblePortfolio?.items} />}
            </div>
          </div>
        </Activity>
        <Activity mode={showInvitations ? 'visible' : 'hidden'}>
          <div className='agent-section-grid'>
            <CreateReferral portfolio={visiblePortfolio} />
            <div className='sc-stack'>
              {(portfolio.isPending || orders.isPending || drafts.isPending) && <Loading text='Загружаем приглашения…' />}
              {(portfolio.error || orders.error || drafts.error) && <ErrorPlate
                error={portfolio.error ?? orders.error ?? drafts.error} title='Не удалось загрузить список приглашений' />}
              {showInvitations && ordinary && <Portfolio data={ordinary} />}
            </div>
          </div>
        </Activity>
      </div>
    </Page>
  </>;
}
