import { Button } from '@alfalab/core-components-button';
import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { useEffect, useState, type KeyboardEvent } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router';
import { Page, useAuth, type QueueGroup } from '@smartcredit/shared';
import { useQueue } from '../api';
import { QueueResults } from '../components/queue/QueueResults';

const GROUPS = [
  { key: 'REVIEW', title: 'Ждут решения' },
  { key: 'PIPELINE', title: 'Конвейер' },
  { key: 'CLIENT', title: 'Ждут клиента' },
  { key: 'CLOSED', title: 'Завершены' },
  { key: null, title: 'Все' },
] as const satisfies readonly { key: QueueGroup | null; title: string }[];

function tabIndexForKey(key: string, index: number): number | null {
  switch (key) {
    case 'ArrowRight': return (index + 1) % GROUPS.length;
    case 'ArrowLeft': return (index + GROUPS.length - 1) % GROUPS.length;
    case 'Home': return 0;
    case 'End': return GROUPS.length - 1;
    default: return null;
  }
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
  const q = (params.get('q') ?? '').slice(0, 200);
  const pageParam = params.get('page');
  const parsedPage = pageParam !== null && /^\d+$/.test(pageParam) ? Number(pageParam) : 0;
  const page = Number.isSafeInteger(parsedPage) && parsedPage >= 0 && parsedPage <= 10_000 ? parsedPage : 0;
  const [searchQuery, setSearchQuery] = useState(q);
  useEffect(() => {
    const timer = window.setTimeout(() => setSearchQuery(q), 180);
    return () => window.clearTimeout(timer);
  }, [q]);
  const updateFilter = (key: string, value: string | null) => setParams((current) => {
    const next = new URLSearchParams(current);
    if (key !== 'page') next.delete('page');
    if (value) next.set(key, value);
    else next.delete(key);
    return next;
  }, { replace: true });
  const setGroup = (value: QueueGroup | null) => updateFilter('group', value ?? 'ALL');
  const queue = useQueue(group, mine, searchQuery, page);
  const counts = queue.data?.counts;
  const busy = queue.isLoading || queue.isPlaceholderData || q !== searchQuery;
  const total = queue.data?.total;
  const selectedId = `queue-tab-${group ?? 'ALL'}`;
  const onTabKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    const next = tabIndexForKey(event.key, index);
    if (next == null) return;
    event.preventDefault();
    const nextGroup = GROUPS[next];
    if (!nextGroup) return;
    setGroup(nextGroup.key);
    document.getElementById(`queue-tab-${nextGroup.key ?? 'ALL'}`)?.focus();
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
            <label htmlFor='queue-search'>Поиск: номер заявки, компания или ИНН</label>
            <Input id='queue-search' block value={q} onChange={(_, { value }) => updateFilter('q', value)} />
          </div>
          <Checkbox label='Только мои' checked={mine} onChange={(_, { checked }) => updateFilter('mine', checked ? 'true' : null)} />
        </div>
        <QueueResults queue={queue} busy={busy} selectedId={selectedId} dossierState={dossierState}
          onOpen={(id) => navigate(`/applications/${id}`, { state: dossierState })} />
        {(page > 0 || queue.data?.hasMore) && <div className='sc-row'>
          <Button view='secondary' disabled={page === 0 || busy} onClick={() => updateFilter('page', String(page - 1))}>Назад</Button>
          <span>Страница {page + 1}</span>
          <Button view='secondary' disabled={!queue.data?.hasMore || busy} onClick={() => updateFilter('page', String(page + 1))}>Далее</Button>
        </div>}
      </div>
    </Page>
  );
}
