import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Activity } from 'react';
import { Link, Navigate, useSearchParams } from 'react-router';
import { AgentDrafts } from '../inPerson/AgentDrafts';
import { InPersonComposer } from '../inPerson/InPersonComposer';
import { useAgentDrafts } from '../inPerson/api';
import { AgentComposer, AgentOrders } from '../orderCheckout/AgentOrders';
import { useSalesOrders } from '../orderCheckout/api';
import { useReferrals, type ReferralPortfolio } from './api';
import { SalesOverview } from './SalesOverview';
import './sales.css';

export const programs: Record<ReferralPortfolio['program'], string> = {
  INTERNAL: 'Сотрудник банка', EXTERNAL: 'Внешний партнёр',
};

export function SalesWorkspace() {
  const { user, logout } = useAuth();
  const [params] = useSearchParams();
  const section = params.get('section');
  const showDrafts = section === 'drafts';
  const showShop = section === 'shop';
  const showMeeting = section === 'meeting';
  const showOverview = !showMeeting && !showDrafts && !showShop;
  const needsDrafts = showDrafts || showOverview;
  const needsOrders = showShop || showOverview;
  const drafts = useAgentDrafts(needsDrafts);
  const orders = useSalesOrders(needsOrders);
  const needsPortfolio = needsOrders || (showDrafts && drafts.isSuccess && drafts.data.some(draft => draft.status === 'ACCEPTED'));
  const portfolio = useReferrals(needsPortfolio);
  const visiblePortfolio = portfolio.isSuccess ? portfolio.data : undefined;
  const refreshing = (needsPortfolio && portfolio.isFetching) || (needsOrders && orders.isFetching) || (needsDrafts && drafts.isFetching);
  const refresh = () => {
    if (needsPortfolio) void portfolio.refetch();
    if (needsOrders) void orders.refetch();
    if (needsDrafts) void drafts.refetch();
  };
  if (section === 'invitations') return <Navigate to='/sales' replace />;
  return <div className='sales-workspace'>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title='Мой бизнес с SigmaBank' subtitle={visiblePortfolio && programs[visiblePortfolio.program]}
      actions={!showMeeting && <Button size={40} view='secondary' loading={refreshing} onClick={refresh}>Обновить</Button>}>
      <nav className='agent-sections' aria-label='Разделы кабинета агента'>
        <Link to='/sales' aria-current={showOverview ? 'page' : undefined}>Обзор результатов</Link>
        <Link to='/sales?section=meeting' aria-current={showMeeting ? 'page' : undefined}>Очная встреча</Link>
        <Link to='/sales?section=drafts' aria-current={showDrafts ? 'page' : undefined}>Очные черновики</Link>
        <Link to='/sales?section=shop' aria-current={showShop ? 'page' : undefined}>Заказы магазина</Link>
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
        <Activity mode={showOverview || showShop ? 'visible' : 'hidden'}>
          <SalesOverview active={showOverview} portfolio={portfolio} orders={orders} drafts={drafts}>
            <aside id='sales-order' aria-label='Новая сделка'>
              <AgentComposer portfolio={visiblePortfolio} />
            </aside>
            {showShop && <div className='sc-stack'>
              {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
              {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
              {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить банковские этапы' />}
              {orders.isSuccess && <AgentOrders orders={orders.data} referrals={visiblePortfolio?.items} />}
            </div>}
          </SalesOverview>
        </Activity>
      </div>
    </Page>
  </div>;
}
