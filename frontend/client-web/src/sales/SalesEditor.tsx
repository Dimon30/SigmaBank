import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDate, formatMonths, StatusBadge } from '@smartcredit/shared';
import { useMutation } from '@tanstack/react-query';
import { useState } from 'react';
import { useSalesActions, type SalesCard } from './api';
import { SalesAssistant } from './SalesAssistant';
import { ManualTerms } from './ManualTerms';
import { displayAmount } from './terms';

export function SalesEditor({ card }: { card: SalesCard }) {
  const actions = useSalesActions(card.id);
  const [assistant, setAssistant] = useState(false);
  const [message, setMessage] = useState('');
  const explain = useMutation({ mutationFn: actions.status });
  const editing = card.canEdit && card.phase === 'EDITING' && card.status === 'DRAFT';
  return <>
    <Card title='Работа с заявкой' aside={<StatusBadge status={card.status} title={card.statusTitle} />}>
      <div className='sc-facts'>
        <Fact label='Следующий шаг'>{card.nextStep}</Fact>
        <Fact label='Доступ до'>{formatDate(card.expiresAt)}</Fact>
        {card.comment && <Fact label='Комментарий клиента'>{card.comment}</Fact>}
      </div>
      <Button view='secondary' size={40} loading={explain.isPending} onClick={() => explain.mutate()}>Объяснить статус</Button>
      {explain.data?.version === card.version && <p role='status'>{explain.data.status}. {explain.data.nextStep}</p>}
      {explain.error && <ErrorPlate error={explain.error} />}
    </Card>
    {editing && assistant ? <SalesAssistant card={card} onClose={() => setAssistant(false)}
      onApplied={() => { setAssistant(false); setMessage('Предложенные изменения сохранены в черновике'); }} /> :
      <Card title='Условия кредита'>
        {editing ? <ManualTerms card={card} onSaved={setMessage} onAssistant={() => { setMessage(''); setAssistant(true); }} /> : <div className='sc-facts'>
          <Fact label='Сумма'>{displayAmount(card.amount)}</Fact>
          <Fact label='Срок'>{formatMonths(card.termMonths)}</Fact>
          <Fact label='Описание цели'>{card.purposeDescription}</Fact>
        </div>}
      </Card>}
    {message && <p role='status'>{message}</p>}
  </>;
}
