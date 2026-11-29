import type { ReactNode } from 'react';
import type { DocumentView } from '../api/types';
import { formatMoney, formatSize } from '../format';

const documentTone = {
  UPLOADED: 'info',
  PROCESSING: 'info',
  RECOGNIZED: 'info',
  UNRECOGNIZED: 'warn',
  FAILED: 'error',
} satisfies Record<DocumentView['status'], string>;

/** Документ клиента: что это, как распознан и что показала сверка. Действия задаёт приложение. */
export function DocumentItem({ doc, onDownload, actions }: { doc: DocumentView; onDownload: () => void; actions?: ReactNode }) {
  const status = doc.usedAsEvidence ? 'Подтверждает выручку' : doc.statusTitle;
  const tone = doc.usedAsEvidence ? 'ok' : documentTone[doc.status];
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
          <span className='sc-doc__meta'>{[documentDescription(doc), doc.method, formatSize(doc.sizeBytes)].filter(Boolean).join(' · ')}</span>
        </div>
        <span className={`sc-doc__status sc-doc__status--${tone}`}>{status}</span>
      </div>
      <DocumentFigures doc={doc} />
      <ul className='sc-doc__checks'>
        {doc.checks
          .filter((c) => !c.text.startsWith('Доходы по документу') && !c.text.startsWith('Выручка по документу'))
          .map((c) => (
            <li key={c.text} className={checkClass(c.ok)}>
              {c.text}
            </li>
          ))}
      </ul>
      {actions && <div className='sc-doc__actions'>{actions}</div>}
    </li>
  );
}

function documentDescription(doc: DocumentView): string | null {
  if (!doc.kindTitle) return null;
  return doc.year ? `${doc.kindTitle} за ${doc.year} г.` : doc.kindTitle;
}

function checkClass(ok: boolean | null): string {
  if (ok === true) return 'sc-doc__check--ok';
  if (ok === false) return 'sc-doc__check--warn';
  return 'sc-doc__check--info';
}

function DocumentFigures({ doc }: { doc: DocumentView }) {
  return (<>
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
  </>);
}
