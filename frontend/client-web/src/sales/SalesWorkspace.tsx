import { displayAmount } from './terms';
import { Button } from '@alfalab/core-components-button';
import { ApiError, Card, ErrorPlate, Fact, formatMonths, Loading, Page, StatusBadge, ThemeButton, useAuth } from '@smartcredit/shared';
import { Link, useParams } from 'react-router';
import { useSalesPortfolio, type SalesCard } from './api';
import { SalesEditor } from './SalesEditor';

function PortfolioItem({ card }: { card: SalesCard }) {
  return <Card title={card.companyName} aside={<StatusBadge status={card.status} title={card.statusTitle} />}>
    <div className='sc-facts'>
      <Fact label='Заявка'>{card.number}</Fact>
      <Fact label='Условия'>{displayAmount(card.amount)} · {formatMonths(card.termMonths)}</Fact>
      <Fact label='Следующий шаг'>{card.nextStep}</Fact>
    </div>
    <Link to={'/sales/' + card.id}>Открыть заявку {card.number}</Link>
  </Card>;
}

export function SalesWorkspace() {
  const { user, logout } = useAuth();
  const { id } = useParams();
  const portfolio = useSalesPortfolio();
  const denied = portfolio.error instanceof ApiError && [401, 403].includes(portfolio.error.status);
  const cards = denied ? undefined : portfolio.data?.filter((entry) => Date.parse(entry.expiresAt) > Date.now());
  const card = cards?.find((entry) => entry.id === id);
  return <>
    <header className='sigma-header'>
      <Link to='/sales' className='sigma-brand'><b>Σ</b><span>SigmaBank<small>КАБИНЕТ АГЕНТА</small></span></Link>
      <div className='sigma-actions'><span>{user?.fullName}</span><ThemeButton /><button className='sigma-logout' type='button' onClick={logout}>Выйти</button></div>
    </header>
    <Page title={id && card ? 'Заявка ' + card.number : 'Портфель клиентов'} subtitle={card?.companyName}
      actions={<Button size={40} view='secondary' loading={portfolio.isFetching} onClick={() => void portfolio.refetch()}>Обновить</Button>}>
      <div className='sc-stack'>
        {id && <Link to='/sales'>← В портфель</Link>}
        {portfolio.isPending && <Loading />}
        {portfolio.error && <ErrorPlate error={portfolio.error} title='Не удалось обновить портфель' />}
        {cards && (id
          ? card ? <SalesEditor key={card.id} card={card} /> : <Card>Доступ к этой заявке закрыт. Откройте портфель доступных заявок.</Card>
          : cards.length ? <div className='sc-grid sc-grid--2'>{cards.map((entry) => <PortfolioItem key={entry.id} card={entry} />)}</div>
          : <Card>Заявок пока нет. Клиент может выбрать вас в своём черновике и предоставить доступ.</Card>)}
      </div>
    </Page>
  </>;
}
