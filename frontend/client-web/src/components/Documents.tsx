import { Button } from '@alfalab/core-components-button';
import { useRef, useState, type DragEvent } from 'react';
import { DocumentItem, ErrorPlate, formatMoney, type ApplicationView, type DocumentView } from '@smartcredit/shared';
import { useAccountingDocuments, useAttachFromAccounting, useDeleteDocument, useDownloadDocument, useUploadDocument } from '../api';

const ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';

/** Загрузка документов: перетаскиванием, выбором файла или из бухгалтерии клиента. */
export function DocumentUpload({ appId, onUploaded }: { appId: string; onUploaded?: (doc: DocumentView) => void }) {
  const upload = useUploadDocument(appId);
  const accounting = useAccountingDocuments();
  const attach = useAttachFromAccounting(appId);
  const input = useRef<HTMLInputElement>(null);
  const [over, setOver] = useState(false);
  const busy = upload.isPending || attach.isPending;

  const send = (files: FileList | null) => {
    Array.from(files ?? []).forEach((file) => upload.mutate(file, { onSuccess: onUploaded }));
  };
  const drop = (e: DragEvent) => {
    e.preventDefault();
    setOver(false);
    send(e.dataTransfer.files);
  };

  return (
    <div className='sc-upload'>
      <label
        className={`sc-dropzone ${over ? 'sc-dropzone--over' : ''} ${busy ? 'sc-dropzone--busy' : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          setOver(true);
        }}
        onDragLeave={() => setOver(false)}
        onDrop={drop}
      >
        <input
          ref={input}
          type='file'
          accept={ACCEPT}
          multiple
          hidden
          onChange={(e) => {
            send(e.target.files);
            e.target.value = '';
          }}
        />
        <span className='sc-dropzone__title'>{busy ? 'Распознаём документ…' : 'Перетащите файл сюда или выберите на компьютере'}</span>
        <span className='sc-dropzone__hint'>
          Отчёт о финансовых результатах или декларация по УСН · PDF, PNG или JPEG до 10 МБ · подойдёт и фото страницы
        </span>
      </label>
      {(accounting.data?.length ?? 0) > 0 && (
        <div className='sc-upload__accounting'>
          <span className='sc-muted'>Из вашей бухгалтерии:</span>
          {accounting.data!.map((d) => (
            <span key={d.form} className='sc-upload__source'>
              <Button
                view='secondary'
                size={32}
                disabled={busy}
                onClick={() => attach.mutate({ form: d.form, format: 'pdf' }, { onSuccess: onUploaded })}
              >
                {d.title}
              </Button>
              <Button view='text' size={32} disabled={busy} onClick={() => attach.mutate({ form: d.form, format: 'png' }, { onSuccess: onUploaded })}>
                скан
              </Button>
            </span>
          ))}
        </div>
      )}
      {(upload.error || attach.error) && <ErrorPlate error={upload.error ?? attach.error} title='Документ не загружен' />}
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
