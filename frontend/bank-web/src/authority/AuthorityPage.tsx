import { Button } from '@alfalab/core-components-button';
import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { ErrorPlate, Loading, Page, unwrap, useAuth, type CompanyAuthorityCase } from '@smartcredit/shared';
import { AuthorityCase } from './AuthorityCase';

type Status = CompanyAuthorityCase['status'];
const filters = [
  { status: 'PENDING', label: 'Ожидают проверки' },
  { status: 'CONFIRMED', label: 'Подтверждены' },
  { status: 'REVOKED', label: 'Отозваны' },
] as const;

export function AuthorityPage() {
  const { api, user } = useAuth();
  const [status, setStatus] = useState<Status>('PENDING');
  const [page, setPage] = useState(0);
  const reviews = useQuery({
    queryKey: ['bank', 'company-authorities', user?.id, status, page],
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/bank/company-authorities', { params: { query: { page, status } }, signal })),
    refetchInterval: 30_000,
  });
  return (
    <Page title='Полномочия представителей' subtitle='Проверьте личность представителя и его право оформлять кредит от имени компании по сведениям банка или документу о полномочиях.'>
      <div className='sc-stack'>
        <div className='sc-queue-tabs' role='group' aria-label='Статус полномочий'>
          {filters.map(item => <button type='button' key={item.status} aria-pressed={status === item.status}
            className={status === item.status ? 'sc-queue-tab sc-queue-tab--active' : 'sc-queue-tab'}
            onClick={() => { setStatus(item.status); setPage(0); }}>{item.label}</button>)}
        </div>
        {reviews.isLoading && <Loading />}
        {reviews.error && <div className='sc-stack'>
          <ErrorPlate error={reviews.error} />
          <div><Button size={32} onClick={() => void reviews.refetch()}>Обновить список</Button></div>
        </div>}
        {reviews.data?.items.length === 0 && <p>В этой группе нет проверок.</p>}
        {reviews.data?.items.map(record => <AuthorityCase key={record.id + ':' + record.version} record={record} />)}
        {(page > 0 || reviews.data?.hasNext) && <div className='sc-row'>
          <Button size={32} disabled={page === 0} onClick={() => setPage(page - 1)}>Назад</Button>
          <Button size={32} disabled={!reviews.data?.hasNext} onClick={() => setPage(page + 1)}>Далее</Button>
        </div>}
      </div>
    </Page>
  );
}
