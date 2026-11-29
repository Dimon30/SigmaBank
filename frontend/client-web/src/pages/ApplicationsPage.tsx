import { Button } from '@alfalab/core-components-button';
import { Typography } from '@alfalab/core-components-typography';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { Card, ErrorPlate, formatDateTime, formatMoney, formatMonths, Loading, Page, StatusBadge } from '@smartcredit/shared';
import { useApplications } from '../api';
import { usePossibleApplications } from '../inPerson/api';
import { PossibleApplications } from '../inPerson/PossibleApplications';
import { SharedPurchases } from '../purchaseOptions/SharedPurchases';
import '../inPerson/in-person.css';

export function ApplicationsPage() {
  const navigate = useNavigate();
  const [search] = useSearchParams();
  const showPossible = search.get('section') === 'possible';
  const possible = usePossibleApplications();
  const possibleCount = possible.isSuccess && possible.data.authorityConfirmed ? possible.data.items.length : 0;
  const { data, isLoading, error } = useApplications();
  return (
    <Page
      title='Мои заявки'
      subtitle='Черновики сохраняются автоматически, статус обновляется сам'
      actions={
        <Button view='accent' size={48} onClick={() => navigate('/credit')}>
          Новая заявка
        </Button>
      }
    >
      <nav className='application-sections' aria-label='Разделы заявок'>
        <Link to='/applications' aria-current={showPossible ? undefined : 'page'}>Мои черновики и заявки</Link>
        <Link to='?section=possible' aria-current={showPossible ? 'page' : undefined}>
          Возможные заявки{possibleCount > 0 ? ' (' + possibleCount + ')' : ''}
        </Link>
      </nav>
      {showPossible ? <PossibleApplications query={possible} /> : <Card>
        {isLoading && <Loading />}
        {error && <ErrorPlate error={error} />}
        {data && data.length === 0 && (
          <Typography.Text view='primary-medium' color='secondary'>
            Заявок пока нет.
          </Typography.Text>
        )}
        {data?.map((a) => (
          <button key={a.id} className='sc-app-row' onClick={() => navigate(`/applications/${a.id}`)}>
            <div className='sc-app-row__main'>
              <span className='sc-app-row__title'>
                {a.productName ?? 'Продукт не выбран'} · {formatMoney(a.amount)} · {formatMonths(a.termMonths)}
              </span>
              <span className='sc-muted'>
                {a.number} · обновлена {formatDateTime(a.updatedAt)}
              </span>
            </div>
            <StatusBadge status={a.status} title={a.stage.title} />
          </button>
        ))}
      </Card>}
      {!showPossible && <SharedPurchases />}
    </Page>
  );
}
