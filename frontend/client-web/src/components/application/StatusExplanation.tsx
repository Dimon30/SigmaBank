import { Button } from '@alfalab/core-components-button';
import { AiNote, ErrorPlate } from '@smartcredit/shared';
import { useExplanation } from '../../api';

export function StatusExplanation({ id }: { id: string }) {
  const explanation = useExplanation(id);
  return <div className='sc-stack'>
    {explanation.data ? <div aria-live='polite'>
      <p>{explanation.data.text}</p>
      <AiNote source={explanation.data.source} model={explanation.data.model} role='client' />
    </div> : <div>
      <Button view='secondary' size={40} loading={explanation.isPending} onClick={() => explanation.mutate()}>Объяснить статус</Button>
    </div>}
    {explanation.error && <ErrorPlate error={explanation.error} title='Не удалось получить пояснение' />}
  </div>;
}
