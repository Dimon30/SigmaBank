import { useId, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, Loading, unwrap, useAuth } from '@smartcredit/shared';

export function AgentPicker({ busy, onConnect }: { busy: boolean; onConnect: (login: string) => void }) {
  const { api } = useAuth();
  const selectId = useId();
  const [open, setOpen] = useState(false);
  const [login, setLogin] = useState('');
  const directory = useQuery({
    queryKey: ['sales-agent-directory'],
    enabled: open,
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/sales-agents', { signal })),
  });
  if (!open) return <div><Button view='secondary' size={40} onClick={() => setOpen(true)}>Подключить агента</Button></div>;
  return <>
    <p>Выбранный агент получит доступ к условиям и статусу этой заявки на 30 дней. Отправить заявку и подписать договор сможете только вы.</p>
    {directory.isPending && <Loading text='Загружаем список агентов…' />}
    {directory.error && <><ErrorPlate error={directory.error} /><Button view='text' onClick={() => void directory.refetch()}>Повторить загрузку списка</Button></>}
    {directory.data?.length === 0 && <p>Агентов пока нет. Вы можете заполнить заявку самостоятельно.</p>}
    {!!directory.data?.length && <div className='sales-choice'>
      <label htmlFor={selectId}>Агент по продажам</label>
      <select id={selectId} value={login} onChange={(event) => setLogin(event.target.value)} disabled={busy}>
        <option value=''>Выберите агента</option>
        {directory.data.map((person) => <option key={person.login} value={person.login}>{person.name}</option>)}
      </select>
    </div>}
    <div className='sc-row'>
      <Button view='accent' disabled={!login || busy} loading={busy} onClick={() => onConnect(login)}>Предоставить доступ</Button>
      <Button view='text' disabled={busy} onClick={() => setOpen(false)}>Закрыть</Button>
    </div>
  </>;
}
