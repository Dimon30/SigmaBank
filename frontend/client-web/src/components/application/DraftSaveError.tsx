import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';

export function DraftSaveError({ message, conflict, saving, retry }: {
  message: string | null;
  conflict: boolean;
  saving: boolean;
  retry: () => Promise<void>;
}) {
  if (!message) return null;
  return (
    <Plate view='negative' title='Черновик не сохранился'>
      <p>{message}</p>
      {conflict && <p>Черновик изменён в другом окне. Можно сохранить введённые здесь поля поверх свежей версии. Остальные поля сохранятся.</p>}
      <Button view='secondary' size={32} loading={saving} onClick={() => void retry()}>
        {conflict ? 'Сохранить мои изменения' : 'Повторить сохранение'}
      </Button>
    </Plate>
  );
}
