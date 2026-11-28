import { useRef, useState } from 'react';
import type { DocumentView } from '@smartcredit/shared';
import { useAttachFromAccounting, useUploadDocument } from '../api';

interface UploadAction {
  name?: string;
  invalidReason?: string;
  send: () => Promise<DocumentView>;
}

function messageOf(error: unknown): string {
  if (error instanceof TypeError) return 'Не удалось связаться с сервером — проверьте подключение и попробуйте ещё раз';
  if (error instanceof Error && error.message) return error.message;
  return 'Не удалось загрузить документ — попробуйте ещё раз';
}

/** Одна операция загрузки за раз; каждый выбранный файл получает результат и callback. */
export function useDocumentUpload(appId: string, onUploaded?: (document: DocumentView) => void) {
  const upload = useUploadDocument(appId);
  const attach = useAttachFromAccounting(appId);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const locked = useRef(false);
  const onUploadedRef = useRef(onUploaded);
  onUploadedRef.current = onUploaded;

  const run = async (actions: UploadAction[]) => {
    if (locked.current || actions.length === 0) return;
    locked.current = true;
    setBusy(true);
    setError(null);
    const failures: string[] = [];
    try {
      for (const action of actions) {
        if (action.invalidReason) {
          failures.push(`${action.name ? `${action.name}: ` : ''}${action.invalidReason}`);
          setError(new Error(failures.join('\n')));
          continue;
        }
        let document: DocumentView;
        try {
          document = await action.send();
        } catch (error) {
          failures.push(`${action.name ? `${action.name}: ` : ''}${messageOf(error)}`);
          setError(new Error(failures.join('\n')));
          continue;
        }
        // Пока сервер отвечал, пользователь мог заполнить форму вручную.
        try { onUploadedRef.current?.(document); } catch {
          failures.push(`${action.name ? `${action.name}: ` : ''}Документ загружен, но не удалось обновить форму. Обновите данные заявки.`);
          setError(new Error(failures.join('\n')));
        }
      }
    } finally {
      locked.current = false;
      setBusy(false);
    }
  };

  const uploadFiles = (files: FileList | File[] | null) => run(Array.from(files ?? []).map((file) => {
    const extensionAllowed = /\.(pdf|png|jpe?g)$/i.test(file.name);
    const mimeAllowed = ['application/pdf', 'image/png', 'image/jpeg'].includes(file.type.toLowerCase());
    const invalidReason = file.size <= 0
      ? 'файл пустой'
      : file.size > 10 * 1024 * 1024
        ? 'размер файла больше 10 МБ'
        : !extensionAllowed || (file.type !== '' && !mimeAllowed)
          ? 'поддерживаются только PDF, PNG и JPEG'
          : undefined;
    return { name: file.name, ...(invalidReason ? { invalidReason } : {}), send: () => upload.mutateAsync(file) };
  }));

  const attachDocument = (source: { form: string; format: 'pdf' | 'png' }) => run([
    { send: () => attach.mutateAsync(source) },
  ]);

  return { busy, error, uploadFiles, attachDocument };
}
