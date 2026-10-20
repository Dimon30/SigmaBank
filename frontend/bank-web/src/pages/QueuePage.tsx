import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { Typography } from '@alfalab/core-components-typography';
import { useState } from 'react';
import { useNavigate } from 'react-router';
import { Card, ErrorPlate, formatDateTime, formatMoney, Loading, Page, StatusBadge, useAuth, type QueueGroup } from '@smartcredit/shared';
import { useQueue } from '../api';

const GROUPS: { key: QueueGroup | null; title: string }[] = [
  { key: 'REVIEW', title: 'Ждут решения' },
  { key: 'PIPELINE', title: 'Конвейер' },
  { key: 'CLIENT', title: 'Ждут клиента' },
  { key: 'CLOSED', title: 'Завершены' },
  { key: null, title: 'Все' },
];

function sla(due: string | null, overdue: boolean): string | null {
  if (!due) return null;
  const minutes = Math.round((new Date(due).getTime() - Date.now()) / 60_000);
  if (overdue) return `SLA просрочен на ${Math.abs(minutes) >= 60 ? `${Math.round(-minutes / 60)} ч` : `${-minutes} мин`}`;
  return minutes >= 60 ? `SLA: осталось ${Math.round(minutes / 60)} ч` : `SLA: осталось ${minutes} мин`;
}

export function QueuePage() {
  const navigate = useNavigate();
  const { user } = useAuth();
  const [group, setGroup] = useState<QueueGroup | null>('REVIEW');
  const [mine, setMine] = useState(false);
  const [q, setQ] = useState('');
  const queue = useQueue(group, mine, q);
  const counts = queue.data?.counts as Record<string, number> | undefined;

  return (
    <Page title='Очередь заявок' subtitle={user ? `${user.fullName} · ${user.position ?? ''}` : undefined}>
      <div className='sc-stack'>
        <div className='sc-queue-tabs' role='tablist'>
          {GROUPS.map((g) => (
            <button
              key={g.title}
              role='tab'
              aria-selected={group === g.key}
              className={`sc-queue-tab ${group === g.key ? 'sc-queue-tab--active' : ''}`}
              onClick={() => setGroup(g.key)}
            >
              {g.title}
              {g.key && counts && <span className='sc-queue-tab__count'>{counts[g.key] ?? 0}</span>}
            </button>
          ))}
        </div>
        <div className='sc-row'>
          <div className='sc-queue-search'>
            <Input label='Поиск: номер заявки, компания или ИНН' block value={q} onChange={(_, { value }) => setQ(value)} />
          </div>
          <Checkbox label='Только мои' checked={mine} onChange={(_, { checked }) => setMine(checked)} />
        </div>
        <Card>
          {queue.isLoading && <Loading />}
          {queue.error && <ErrorPlate error={queue.error} />}
          {queue.data && queue.data.items.length === 0 && (
            <Typography.Text view='primary-medium' color='secondary'>
              В этой группе заявок нет.
            </Typography.Text>
          )}
          {queue.data && queue.data.items.length > 0 && (
            <table className='sc-table sc-queue'>
              <thead>
                <tr>
                  <th>Заявка</th>
                  <th>Компания</th>
                  <th>Продукт и сумма</th>
                  <th>Статус</th>
                  <th>Скоринг</th>
                  <th>Почему у специалиста</th>
                  <th>Обновлена</th>
                </tr>
              </thead>
              <tbody>
                {queue.data.items.map((a) => (
                  <tr key={a.id} onClick={() => navigate(`/applications/${a.id}`)} className={a.slaOverdue ? 'sc-queue__overdue' : ''}>
                    <td>
                      <div className='sc-strong'>{a.number}</div>
                      {sla(a.slaDueAt, a.slaOverdue) && (
                        <div className={a.slaOverdue ? 'sc-sla sc-sla--overdue' : 'sc-sla'}>{sla(a.slaDueAt, a.slaOverdue)}</div>
                      )}
                    </td>
                    <td>
                      <div className='sc-strong'>{a.companyName}</div>
                      <div className='sc-muted'>ИНН {a.inn}</div>
                    </td>
                    <td>
                      <div>{a.productName ?? '—'}</div>
                      <div className='sc-muted'>
                        {formatMoney(a.amount)} · {a.termMonths ?? '—'} мес.
                      </div>
                    </td>
                    <td>
                      <StatusBadge status={a.status} title={a.statusTitle} />
                      {a.assignee && <div className='sc-muted'>{a.assignee}</div>}
                    </td>
                    <td>{a.score != null ? <span className={`sc-grade sc-grade--${a.grade}`}>{a.grade} · {a.score}</span> : '—'}</td>
                    <td>
                      {a.flags.map((f) => (
                        <span key={f} className='sc-flag'>
                          {f}
                        </span>
                      ))}
                    </td>
                    <td className='sc-muted'>{formatDateTime(a.updatedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      </div>
    </Page>
  );
}
