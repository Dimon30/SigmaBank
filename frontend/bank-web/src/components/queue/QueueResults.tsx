import { Typography } from '@alfalab/core-components-typography';
import { Card, ErrorPlate, Loading, type QueueItem } from '@smartcredit/shared';
import type { useQueue } from '../../api';
import { QueueTable } from './QueueTable';

interface Props {
  queue: ReturnType<typeof useQueue>;
  busy: boolean;
  selectedId: string;
  dossierState: { queueSearch: string };
  onOpen: (id: string) => void;
}

export function QueueResults({ queue, busy, selectedId, dossierState, onOpen }: Props) {
  return (
    <div id='queue-results' role='tabpanel' aria-labelledby={selectedId} aria-busy={busy || queue.isFetching}>
      <Card className='sc-queue-results'>
        {busy && <Loading />}
        {queue.error && <ErrorPlate error={queue.error} />}
        {!busy && queue.data && <QueueContents items={queue.data.items} dossierState={dossierState} onOpen={onOpen} />}
      </Card>
    </div>
  );
}

function QueueContents({ items, dossierState, onOpen }: Pick<Props, 'dossierState' | 'onOpen'> & { items: QueueItem[] }) {
  if (items.length === 0) return <Typography.Text view='primary-medium' color='secondary'>В этой группе заявок нет.</Typography.Text>;
  return <QueueTable items={items} dossierState={dossierState} onOpen={onOpen} />;
}
