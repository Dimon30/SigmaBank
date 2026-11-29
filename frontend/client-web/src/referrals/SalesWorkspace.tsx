import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDateTime, Loading, Page, ThemeButton, useAuth } from '@smartcredit/shared';
import { Link } from 'react-router';
import { useState, type MouseEvent } from 'react';
import { CreateReferral } from './CreateReferral';
import { AgentComposer, AgentOrders } from '../orderCheckout/AgentOrders';
import { useSalesOrders } from '../orderCheckout/api';
import { useReferrals, type Referral, type ReferralPortfolio } from './api';

import { formatCommission, referralNumber, stages, tariffText } from './presentation';
import { matchesDealFilter, type DealFilter } from './analytics';
import { SalesAnalytics } from './SalesAnalytics';
import './sales.css';

export const programs: Record<ReferralPortfolio['program'], string> = {
  INTERNAL: 'Сотрудник банка', EXTERNAL: 'Внешний партнёр',
};

function navigateToSection(event: MouseEvent<HTMLAnchorElement>) {
  event.preventDefault();
  const id = event.currentTarget.hash.slice(1);
  const section = document.getElementById(id);
  section?.scrollIntoView({ block: 'start' });
  const heading = section?.querySelector('h2');
  if (heading) { heading.tabIndex = -1; heading.focus({ preventScroll: true }); }
}

function Reward({ item }: { item: Referral }) {
  if (item.rewardStatus === 'ACCRUED' && item.rewardRub != null) return <>Начислено {formatCommission(item.rewardRub)}</>;
  if (item.rewardStatus === 'ACCRUED') return <>Начислено · сумма уточняется</>;
  if (item.rewardStatus === 'CANCELLED') return <>Начисление отменено</>;
  return <>{tariffText(item)}. Начисление при заключении договора.</>;
}

function Portfolio({ data }: { data: ReferralPortfolio }) {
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

export function SalesWorkspace() {
  const { user, logout } = useAuth();
  const portfolio = useReferrals();
  const orders = useSalesOrders();
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<DealFilter>('ALL');
  const orderIds = new Set(orders.data?.map((item) => item.id));
  const referralsById = new Map(portfolio.data?.items.map((item) => [item.id, item]));
  const query = search.trim().toLocaleLowerCase('ru-RU');
  const matchesSearch = (text: string) => text.toLocaleLowerCase('ru-RU').includes(query);
  const visibleOrders = orders.data?.filter((item) => matchesDealFilter(referralsById.get(item.id), filter)
    && matchesSearch([item.number, item.id, ...item.items.map((line) => line.name)].join(' ')));
  const ordinary = portfolio.data && { ...portfolio.data, items: portfolio.data.items.filter((item) => !orderIds.has(item.id)
    && matchesDealFilter(item, filter) && matchesSearch(item.id)) };
  const showDeals = (next: DealFilter) => {
    setFilter(next);
    setSearch('');
    document.getElementById('sales-deals')?.scrollIntoView({ block: 'start' });
    document.getElementById('sales-deals-title')?.focus({ preventScroll: true });
  };
  const refresh = () => { void portfolio.refetch(); void orders.refetch(); };
  return <div className='sales-workspace'>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title='Мой бизнес с SigmaBank' subtitle={portfolio.data ? `${programs[portfolio.data.program]} · сделки, клиенты и вознаграждение` : 'Кабинет агента'}
      actions={<Button size={40} view='secondary' loading={portfolio.isFetching || orders.isFetching} onClick={refresh}>Обновить</Button>}>
      <nav className='sales-nav' aria-label='Разделы кабинета агента'>
        <a href='#sales-overview' onClick={navigateToSection}>Обзор результатов</a><a href='#sales-deals' onClick={navigateToSection}>Мои сделки</a>
        <a href='#sales-invite' onClick={navigateToSection}>Пригласить клиента <span aria-hidden='true'>↗</span></a>
        <a href='#sales-order' onClick={navigateToSection}>Создать заказ <span aria-hidden='true'>↗</span></a>
      </nav>
      <div className='sc-stack'>
        {portfolio.isPending && <Loading text='Загружаем результаты и вознаграждение…' />}
        {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить результаты. Повторите загрузку кнопкой «Обновить»' />}
        {portfolio.data && <SalesAnalytics portfolio={portfolio.data} onShowAccrued={() => showDeals('ACCRUED')}
          onShowActionRequired={() => showDeals('ACTION_REQUIRED')} />}
        <div className='sales-workbench'>
        <section className='sc-stack sales-deals' id='sales-deals' aria-labelledby='sales-deals-title'>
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
          {(orders.data || portfolio.data) && <p className='sales-caption' role='status'>
            Найдено: {(visibleOrders?.length ?? 0) + (ordinary?.items.length ?? 0)}
            {!orders.data && ' · заказы пока недоступны'}
            {!portfolio.data && ' · банковские этапы пока недоступны'}
          </p>}
          {orders.isPending && <Loading text='Загружаем заказы и этапы…' />}
          {orders.error && <ErrorPlate error={orders.error} title='Не удалось обновить заказы' />}
          {visibleOrders && <AgentOrders orders={visibleOrders} referrals={portfolio.data?.items} />}
          {ordinary && <Portfolio data={ordinary} />}
        </section>
        <aside className='sc-stack sales-create' aria-label='Новая сделка'>
          <div id='sales-invite'><CreateReferral portfolio={portfolio.data} /></div>
          <div id='sales-order'><AgentComposer portfolio={portfolio.data} /></div>
        </aside>
        </div>
        </div>
    </Page>
  </div>;
}
