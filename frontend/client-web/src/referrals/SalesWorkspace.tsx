import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Activity } from 'react';
import { Link, useSearchParams } from 'react-router';
import { AgentDrafts } from '../inPerson/AgentDrafts';
import { InPersonComposer } from '../inPerson/InPersonComposer';
import { useAgentDrafts } from '../inPerson/api';
import { AgentComposer, AgentOrders } from '../orderCheckout/AgentOrders';
import { useSalesOrders } from '../orderCheckout/api';
import { useReferrals, type ReferralPortfolio } from './api';
import { CreateReferral } from './CreateReferral';
import { Portfolio } from './Portfolio';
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
  const showInvitations = section === 'invitations';
  const showMeeting = section === 'meeting';
  const showOverview = !showMeeting && !showDrafts && !showShop && !showInvitations;
  const needsDrafts = showDrafts || showInvitations || showOverview;
  const needsOrders = showShop || showInvitations || showOverview;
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
        <Activity mode={showOverview || showShop || showInvitations ? 'visible' : 'hidden'}>
          <SalesOverview active={showOverview} portfolio={portfolio} orders={orders} drafts={drafts}>
            <aside className={showOverview ? 'sc-stack sales-create' : 'sc-stack'} aria-label='Новая сделка'>
              <Activity mode={showOverview || showInvitations ? 'visible' : 'hidden'}>
                <div id='sales-invite'><CreateReferral portfolio={visiblePortfolio} /></div>
              </Activity>
              <Activity mode={showOverview || showShop ? 'visible' : 'hidden'}>
                <div id='sales-order'><AgentComposer portfolio={visiblePortfolio} /></div>
              </Activity>
            </aside>
            {showShop && <div className='sc-stack'>
              {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
              {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
              {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить банковские этапы' />}
              {orders.isSuccess && <AgentOrders orders={orders.data} referrals={visiblePortfolio?.items} />}
            </div>}
            {showInvitations && <div className='sc-stack'>
              {(portfolio.isPending || orders.isPending || drafts.isPending) && <Loading text='Загружаем приглашения…' />}
              {(portfolio.error || orders.error || drafts.error) && <ErrorPlate
                error={portfolio.error ?? orders.error ?? drafts.error} title='Не удалось загрузить список приглашений' />}
              {ordinary && <Portfolio data={ordinary} />}
            </div>}
          </SalesOverview>
        </Activity>
      </div>
    </Page>
  </div>;
}
