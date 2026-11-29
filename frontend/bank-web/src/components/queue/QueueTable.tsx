import { Link } from 'react-router';
import { formatDateTime, formatMoney, StatusBadge, type QueueItem } from '@smartcredit/shared';

function sla(minutes: number | null, overdue: boolean): string | null {
  if (minutes == null) return null;
  if (overdue) return `SLA просрочен на ${Math.abs(minutes) >= 60 ? `${Math.round(-minutes / 60)} ч` : `${-minutes} мин`}`;
  return minutes >= 60 ? `SLA: осталось ${Math.round(minutes / 60)} ч` : `SLA: осталось ${minutes} мин`;
}

interface TableProps { items: QueueItem[]; dossierState: { queueSearch: string }; onOpen: (id: string) => void }

export function QueueTable({ items, dossierState, onOpen }: TableProps) {
  return (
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
                {items.map((a) => (
                  <QueueRow key={a.id} item={a} dossierState={dossierState} onOpen={onOpen} />
                ))}
              </tbody>
            </table>
  );
}

function QueueRow({ item: a, dossierState, onOpen }: Omit<TableProps, 'items'> & { item: QueueItem }) {
  return (
    <tr onClick={() => onOpen(a.id)} className={a.slaOverdue ? 'sc-queue__overdue' : ''}>
                    <td>
                      <Link className='sc-strong sc-queue-link' to={`/applications/${a.id}`} state={dossierState} onClick={(event) => event.stopPropagation()} aria-label={`Открыть заявку ${a.number}`}>{a.number}</Link>
                      {sla(a.slaRemainingMinutes, a.slaOverdue) && (
                        <div className={a.slaOverdue ? 'sc-sla sc-sla--overdue' : 'sc-sla'}>{sla(a.slaRemainingMinutes, a.slaOverdue)}</div>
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
                    <td data-label='Скоринг'>{a.score != null ? <span className={`sc-grade sc-grade--${a.grade}`}>{a.grade} · {a.score}</span> : '—'}</td>
                    <td data-label='Почему у специалиста'>
                      {a.flags.map((f) => (
                        <span key={f} className='sc-flag'>
                          {f}
                        </span>
                      ))}
                    </td>
                    <td data-label='Обновлена' className='sc-muted'>{formatDateTime(a.updatedAt)}</td>
                  </tr>
  );
}
