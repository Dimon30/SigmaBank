import { useRef, useState } from 'react';
import type { DocumentView } from '@smartcredit/shared';
import { useAttachFromAccounting, useUploadDocument } from '../api';

interface UploadAction {
  name?: string;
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
        let document: DocumentView;
        try {
          document = await action.send();
        } catch (error) {
          failures.push(`${action.name ? `${action.name}: ` : ''}${messageOf(error)}`);
          setError(new Error(failures.join('\n')));
          continue;
        }
        // Пока сервер отвечал, пользователь мог заполнить форму вручную.
        onUploadedRef.current?.(document);
      }
    } finally {
      locked.current = false;
      setBusy(false);
    }
  };

  const uploadFiles = (files: FileList | File[] | null) => run(Array.from(files ?? []).map((file) => ({
    name: file.name,
    send: () => upload.mutateAsync(file),
  })));

  const attachDocument = (source: { form: string; format: 'pdf' | 'png' }) => run([
    { send: () => attach.mutateAsync(source) },
  ]);

  return { busy, error, uploadFiles, attachDocument };
}
