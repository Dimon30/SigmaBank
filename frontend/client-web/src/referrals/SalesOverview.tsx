import { ErrorPlate, Loading } from '@smartcredit/shared';
import { useState, type MouseEvent, type ReactNode } from 'react';
import { AgentDrafts } from '../inPerson/AgentDrafts';
import type { useAgentDrafts } from '../inPerson/api';
import { AgentOrders } from '../orderCheckout/AgentOrders';
import type { useSalesOrders } from '../orderCheckout/api';
import type { useReferrals } from './api';
import { matchesDealFilter, type DealFilter } from './analytics';
import { Portfolio } from './Portfolio';
import { SalesAnalytics } from './SalesAnalytics';

function navigateToSection(event: MouseEvent<HTMLAnchorElement>) {
  event.preventDefault();
  const id = event.currentTarget.hash.slice(1);
  const section = document.getElementById(id);
  section?.scrollIntoView({ block: 'start' });
  const heading = section?.querySelector('h2');
  if (heading) { heading.tabIndex = -1; heading.focus({ preventScroll: true }); }
}

export function SalesOverview({ active, portfolio, orders, drafts, children }: {
  active: boolean;
  children: ReactNode;
  portfolio: ReturnType<typeof useReferrals>;
  orders: ReturnType<typeof useSalesOrders>;
  drafts: ReturnType<typeof useAgentDrafts>;
}) {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<DealFilter>('ALL');
  const orderIds = new Set(orders.data?.map(item => item.id));
  const draftsById = new Map(drafts.data?.map(item => [item.id, item]));
  const knownIds = new Set([...(orders.data ?? []), ...(drafts.data ?? [])].map(item => item.id));
  const referralsById = new Map(portfolio.data?.items.map((item) => [item.id, item]));
  const query = search.trim().toLocaleLowerCase('ru-RU');
  const matchesSearch = (text: string) => text.toLocaleLowerCase('ru-RU').includes(query);
  const visibleOrders = orders.data?.filter((item) => matchesDealFilter(referralsById.get(item.id), filter)
    && matchesSearch([item.number, item.id, draftsById.get(item.id)?.inn, draftsById.get(item.id)?.description,
      draftsById.get(item.id)?.purchaseOrder?.item, ...item.items.map((line) => line.name)].join(' ')));
  const visibleDrafts = drafts.data?.filter(item => !orderIds.has(item.id) &&
    ((item.status === 'DECLINED' && filter === 'CLOSED') || matchesDealFilter(referralsById.get(item.id), filter))
    && matchesSearch([item.inn, item.id, item.description, item.purchaseOrder?.item].join(' ')));
  const ordinary = drafts.data && portfolio.data && { ...portfolio.data, items: portfolio.data.items.filter((item) => !knownIds.has(item.id)
    && matchesDealFilter(item, filter) && matchesSearch(item.id)) };
  const showDeals = (next: DealFilter) => {
    setFilter(next);
    setSearch('');
    document.getElementById('sales-deals')?.scrollIntoView({ block: 'start' });
    document.getElementById('sales-deals-title')?.focus({ preventScroll: true });
  };
  return <>
    {active && <nav className='sales-nav' aria-label='Быстрые действия'>
      <a href='#sales-deals' onClick={navigateToSection}>Мои сделки</a>
      <a href='#sales-invite' onClick={navigateToSection}>Пригласить клиента <span aria-hidden='true'>↗</span></a>
      <a href='#sales-order' onClick={navigateToSection}>Создать заказ <span aria-hidden='true'>↗</span></a>
    </nav>}
    <div className='sc-stack'>
      {active && portfolio.isPending && <Loading text='Загружаем результаты и вознаграждение…' />}
      {active && portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить результаты. Повторите загрузку кнопкой «Обновить»' />}
      {active && portfolio.data && <SalesAnalytics portfolio={portfolio.data} onShowAccrued={() => showDeals('ACCRUED')}
        onShowActionRequired={() => showDeals('ACTION_REQUIRED')} />}
      <div className={active ? 'sales-workbench' : 'agent-section-grid'}>
        {active && <section className='sc-stack sales-deals' id='sales-deals' aria-labelledby='sales-deals-title'>
          <div className='sales-section-heading'><div><div className='sales-eyebrow'>Ваш портфель</div>
            <h2 id='sales-deals-title' tabIndex={-1}>Мои сделки</h2></div>
            <span className='sales-caption'>Этапы обновляются автоматически</span></div>
          <div className='sales-filters'>
            <label>Поиск по сделкам<input type='search' value={search} placeholder='Номер заказа, приглашение или товар'
              onChange={(event) => setSearch(event.target.value)} /></label>
            <label>Показать<select aria-label='Показать' disabled={!portfolio.data} value={filter} onChange={(event) => setFilter(event.target.value as DealFilter)}>
              <option value='ALL'>Все сделки</option><option value='ACTIVE'>Активные заявки</option>
              <option value='ACTION_REQUIRED'>Нужен ответ клиента</option><option value='ACCRUED'>С начислением</option>
              <option value='CLOSED'>Завершённые</option>
            </select></label>
            {(search || filter !== 'ALL') && <button type='button' onClick={() => { setSearch(''); setFilter('ALL'); }}>Сбросить</button>}
          </div>
          {(orders.data || portfolio.data || drafts.data) && <p className='sales-caption' role='status'>
            Найдено: {(visibleOrders?.length ?? 0) + (ordinary?.items.length ?? 0) + (visibleDrafts?.length ?? 0)}
            {!orders.data && ' · заказы пока недоступны'}
            {!portfolio.data && ' · банковские этапы пока недоступны'}
            {!drafts.data && ' · очные черновики пока недоступны'}
          </p>}
          {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
          {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
          {visibleOrders && <AgentOrders orders={visibleOrders} referrals={portfolio.data?.items} />}
          {drafts.error && <ErrorPlate error={drafts.error} title='Не удалось обновить очные черновики' />}
          {visibleDrafts && visibleDrafts.length > 0 && <AgentDrafts drafts={visibleDrafts} referrals={portfolio.data?.items} />}
          {ordinary && <Portfolio data={ordinary} />}
        </section>}
        {children}
      </div>
    </div>
  </>;
}
