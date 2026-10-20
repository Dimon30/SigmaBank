import type { ReactNode } from 'react';
import type { DocumentView } from '../api/types';
import { formatMoney, formatSize } from '../format';

/** Документ клиента: что это, как распознан и что показала сверка. Действия задаёт приложение. */
export function DocumentItem({ doc, onDownload, actions }: { doc: DocumentView; onDownload: () => void; actions?: ReactNode }) {
  const what = doc.kindTitle ? (doc.year ? `${doc.kindTitle} за ${doc.year} г.` : doc.kindTitle) : null;
  const status = doc.usedAsEvidence ? 'Подтверждает выручку' : doc.statusTitle;
  const tone = doc.usedAsEvidence ? 'ok' : doc.status === 'RECOGNIZED' ? 'info' : 'warn';
  return (
    <li className='sc-doc'>
      <div className='sc-doc__head'>
        <span className='sc-doc__icon' aria-hidden>
          {doc.contentType === 'application/pdf' ? 'PDF' : 'IMG'}
        </span>
        <div className='sc-doc__main'>
          <button type='button' className='sc-doc__name' onClick={onDownload} title='Скачать'>
            {doc.fileName}
          </button>
          <span className='sc-doc__meta'>{[what, doc.method, formatSize(doc.sizeBytes)].filter(Boolean).join(' · ')}</span>
        </div>
        <span className={`sc-doc__status sc-doc__status--${tone}`}>{status}</span>
      </div>
      {doc.revenue != null && (
        <div className='sc-doc__figures'>
          <span>
            {doc.kind === 'USN_DECLARATION' ? 'Доходы' : 'Выручка'} (стр. {doc.revenueLine}): <b>{formatMoney(doc.revenue)}</b>
          </span>
          {doc.annualizedRevenue != null && (
            <span>
              в годовом выражении: <b>{formatMoney(doc.annualizedRevenue)}</b>
            </span>
          )}
          {doc.netProfit != null && (
            <span>
              Чистая прибыль (стр. 2400): <b>{formatMoney(doc.netProfit)}</b>
            </span>
          )}
        </div>
      )}
      <ul className='sc-doc__checks'>
        {doc.checks
          .filter((c) => !c.text.startsWith('Доходы по документу') && !c.text.startsWith('Выручка по документу'))
          .map((c) => (
            <li key={c.text} className={c.ok === true ? 'sc-doc__check--ok' : c.ok === false ? 'sc-doc__check--warn' : 'sc-doc__check--info'}>
              {c.text}
            </li>
          ))}
      </ul>
      {actions && <div className='sc-doc__actions'>{actions}</div>}
    </li>
  );
}
