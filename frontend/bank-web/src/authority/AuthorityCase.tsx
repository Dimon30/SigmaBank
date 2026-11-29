import { Button } from '@alfalab/core-components-button';
import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Card, ErrorPlate, unwrap, useAuth, type CompanyAuthorityCase } from '@smartcredit/shared';

export function AuthorityCase({ record }: { record: CompanyAuthorityCase }) {
  const [checked, setChecked] = useState(false);
  const { api } = useAuth();
  const cache = useQueryClient();
  const revoke = record.status === 'CONFIRMED';
  const change = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/bank/company-authorities/{id}/decision', {
      params: { path: { id: record.id } },
      body: { action: revoke ? 'REVOKE' : 'CONFIRM', version: record.version },
    })),
    onSettled: () => cache.invalidateQueries({ queryKey: ['bank', 'company-authorities'] }),
  });

  return (
    <Card title={record.companyName}>
      <div className='sc-stack'>
        <p>ИНН {record.inn} · {record.representativeName}{record.position && ` · ${record.position}`}</p>
        <label className='sc-authority-check'>
          <input type='checkbox' checked={checked} onChange={event => setChecked(event.target.checked)} />
          {revoke ? 'Подтверждаю отзыв полномочий' : 'Полномочия представителя проверены банком'}
        </label>
        {change.error && <ErrorPlate error={change.error} />}
        <div><Button view={revoke ? 'secondary' : 'accent'} size={40} disabled={!checked || change.isPending} loading={change.isPending} onClick={() => change.mutate()}>
          {revoke ? 'Отозвать полномочия' : 'Подтвердить полномочия'}
        </Button></div>
      </div>
    </Card>
  );
}
