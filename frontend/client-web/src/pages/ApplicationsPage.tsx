import { Button } from '@alfalab/core-components-button';
import { Typography } from '@alfalab/core-components-typography';
import { useNavigate } from 'react-router';
import { Card, ErrorPlate, formatDateTime, formatMoney, formatMonths, Loading, Page, StatusBadge } from '@smartcredit/shared';
import { useApplications } from '../api';

export function ApplicationsPage() {
  const navigate = useNavigate();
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
      <Card>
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
      </Card>
    </Page>
  );
}
