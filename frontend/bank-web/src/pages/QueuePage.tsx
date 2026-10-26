import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useState, type KeyboardEvent } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router';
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
  const location = useLocation();
  const dossierState = { queueSearch: location.search };
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const groupParam = params.get('group');
  const group = groupParam === 'ALL' ? null : GROUPS.find((g) => g.key === groupParam)?.key ?? 'REVIEW';
  const mine = params.get('mine') === 'true';
  const q = params.get('q') ?? '';
  const [searchQuery, setSearchQuery] = useState(q);
  useEffect(() => {
    const timer = window.setTimeout(() => setSearchQuery(q), 180);
    return () => window.clearTimeout(timer);
  }, [q]);
  const updateFilter = (key: string, value: string | null) => setParams((current) => {
    const next = new URLSearchParams(current);
    if (value) next.set(key, value);
    else next.delete(key);
    return next;
  }, { replace: true });
  const setGroup = (value: QueueGroup | null) => updateFilter('group', value ?? 'ALL');
  const queue = useQueue(group, mine, searchQuery);
  const counts = queue.data?.counts as Record<string, number> | undefined;
  const busy = queue.isLoading || queue.isPlaceholderData || q !== searchQuery;
  const total = counts ? Object.values(counts).reduce((sum, count) => sum + count, 0) : undefined;
  const selectedId = `queue-tab-${group ?? 'ALL'}`;
  const onTabKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    const next = event.key === 'ArrowRight' ? (index + 1) % GROUPS.length
      : event.key === 'ArrowLeft' ? (index + GROUPS.length - 1) % GROUPS.length
        : event.key === 'Home' ? 0 : event.key === 'End' ? GROUPS.length - 1 : null;
    if (next == null) return;
    event.preventDefault();
    setGroup(GROUPS[next].key);
    document.getElementById(`queue-tab-${GROUPS[next].key ?? 'ALL'}`)?.focus();
  };

  return (
    <Page title='Очередь заявок' subtitle={user ? `${user.fullName} · ${user.position ?? ''}` : undefined}>
      <div className='sc-stack'>
        <div className='sc-queue-tabs' role='tablist' aria-label='Статус заявок'>
          {GROUPS.map((g, index) => (
            <button
              key={g.title}
              id={`queue-tab-${g.key ?? 'ALL'}`}
              type='button'
              role='tab'
              aria-selected={group === g.key}
              aria-controls='queue-results'
              tabIndex={group === g.key ? 0 : -1}
              className={`sc-queue-tab ${group === g.key ? 'sc-queue-tab--active' : ''}`}
              onClick={() => setGroup(g.key)}
              onKeyDown={(event) => onTabKeyDown(event, index)}
            >
              {g.title}
              <span className='sc-queue-tab__count'>{g.key ? counts?.[g.key] ?? '—' : total ?? '—'}</span>
            </button>
          ))}
        </div>
        <div className='sc-row'>
          <div className='sc-queue-search'>
            <Input label='Поиск: номер заявки, компания или ИНН' block value={q} onChange={(_, { value }) => updateFilter('q', value)} />
          </div>
          <Checkbox label='Только мои' checked={mine} onChange={(_, { checked }) => updateFilter('mine', checked ? 'true' : null)} />
        </div>
        <div id='queue-results' role='tabpanel' aria-labelledby={selectedId} aria-busy={busy || queue.isFetching}>
        <Card className='sc-queue-results'>
          {busy && <Loading />}
          {queue.error && <ErrorPlate error={queue.error} />}
          {!busy && queue.data && queue.data.items.length === 0 && (
            <Typography.Text view='primary-medium' color='secondary'>
              В этой группе заявок нет.
            </Typography.Text>
          )}
          {!busy && queue.data && queue.data.items.length > 0 && (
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
                  <tr key={a.id} onClick={() => navigate(`/applications/${a.id}`, { state: dossierState })} className={a.slaOverdue ? 'sc-queue__overdue' : ''}>
                    <td>
                      <Link className='sc-strong sc-queue-link' to={`/applications/${a.id}`} state={dossierState} onClick={(event) => event.stopPropagation()} aria-label={`Открыть заявку ${a.number}`}>{a.number}</Link>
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
      </div>
    </Page>
  );
}
