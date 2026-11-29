import { Button } from '@alfalab/core-components-button';
import { useState, type DragEvent } from 'react';
import { DocumentItem, ErrorPlate, formatMoney, type ApplicationView, type DocumentView } from '@smartcredit/shared';
import { useAccountingDocuments, useDeleteDocument, useDownloadDocument, useDownloadSampleRevenue } from '../api';
import { useDocumentUpload } from '../hooks/useDocumentUpload';

const ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';

/** Загрузка документов: перетаскиванием, выбором файла или из бухгалтерии клиента. */
export function DocumentUpload({ appId, onUploaded }: { appId: string; onUploaded?: (doc: DocumentView) => void }) {
  const accounting = useAccountingDocuments();
  const sample = useDownloadSampleRevenue();
  const sources = accounting.data?.filter(document => document.form !== 'TEST_REVENUE') ?? [];
  const { busy, error, uploadFiles, attachDocument } = useDocumentUpload(appId, onUploaded);
  const [over, setOver] = useState(false);
  const drop = (e: DragEvent) => {
    e.preventDefault();
    setOver(false);
    if (!busy) void uploadFiles(e.dataTransfer.files);
  };

  return (
    <div className='sc-upload' aria-busy={busy}>
      <label
        className={`sc-dropzone ${over ? 'sc-dropzone--over' : ''} ${busy ? 'sc-dropzone--busy' : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          if (!busy) setOver(true);
        }}
        onDragLeave={() => setOver(false)}
        onDrop={drop}
      >
        <input
          type='file'
          aria-label='Загрузить документы'
          accept={ACCEPT}
          multiple
          className='sc-dropzone__input'
          disabled={busy}
          onChange={(e) => {
            void uploadFiles(e.target.files);
            e.target.value = '';
          }}
        />
        <span className='sc-dropzone__title'>{busy ? 'Распознаём документ…' : 'Перетащите файл сюда или выберите на компьютере'}</span>
        <span className='sc-dropzone__hint'>
          Отчёт о финансовых результатах или декларация по УСН · PDF, PNG или JPEG до 10 МБ · подойдёт и фото страницы
        </span>
      </label>
      {accounting.data?.some(document => document.form === 'TEST_REVENUE') && <div className='sc-upload__sample'>
        <span className='sc-muted'>Для проверки загрузки: PDF с тестовой выручкой и ИНН вашей компании.</span>
        <div className='sc-row'>
          <Button view='secondary' size={40} loading={sample.isPending} onClick={() => sample.mutate()}>Скачать тестовый файл с выручкой</Button>
          <Button view='text' size={40} disabled={busy} onClick={() => void attachDocument({ form: 'TEST_REVENUE', format: 'pdf' })}>Прикрепить тестовый файл</Button>
        </div>
      </div>}
      {accounting.error && <ErrorPlate error={accounting.error} title='Не удалось загрузить список документов из бухгалтерии' />}
      {sample.error && <ErrorPlate error={sample.error} title='Не удалось скачать тестовый файл' />}
      {sources.length > 0 && (
        <div className='sc-upload__accounting'>
          <span className='sc-muted'>Из вашей бухгалтерии:</span>
          {sources.map((d) => (
            <span key={d.form} className='sc-upload__source'>
              <Button
                view='secondary'
                size={32}
                disabled={busy}
                onClick={() => void attachDocument({ form: d.form, format: 'pdf' })}
              >
                {d.title}
              </Button>
              <Button view='text' size={32} disabled={busy} onClick={() => void attachDocument({ form: d.form, format: 'png' })}>
                скан
              </Button>
            </span>
          ))}
        </div>
      )}
      {error && <ErrorPlate error={error} title='Документ не загружен' />}
    </div>
  );
}

/** Приложенные документы со сверкой; в черновике — «подставить в заявку» и удаление. */
export function DocumentList({ app, onApply }: { app: ApplicationView; onApply?: (doc: DocumentView) => void }) {
  const remove = useDeleteDocument(app.id);
  const download = useDownloadDocument(app.id);
  if (app.documents.length === 0) return null;
  return (
    <>
      <ul className='sc-doclist'>
        {app.documents.map((d) => (
          <DocumentItem
            key={d.id}
            doc={d}
            onDownload={() => download.mutate(d)}
            actions={
              (onApply && d.revenue != null) || d.canDelete ? (
                <>
                  {onApply && d.revenue != null && (
                    <Button view='secondary' size={32} onClick={() => onApply(d)}>
                      Подставить в заявку: выручка {formatMoney(d.annualizedRevenue ?? d.revenue)}
                      {d.netProfit != null ? `, прибыль ${formatMoney(d.netProfit)}` : ''}
                    </Button>
                  )}
                  {d.canDelete && (
                    <Button view='text' size={32} loading={remove.isPending && remove.variables === d.id} onClick={() => remove.mutate(d.id)}>
                      Удалить
                    </Button>
                  )}
                </>
              ) : undefined
            }
          />
        ))}
      </ul>
      {(remove.error || download.error) && <ErrorPlate error={remove.error ?? download.error} />}
    </>
  );
}
