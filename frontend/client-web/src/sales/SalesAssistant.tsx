import { Button } from '@alfalab/core-components-button';
import { useMutation } from '@tanstack/react-query';
import { Card, ErrorPlate, formatMonths } from '@smartcredit/shared';
import { useSalesActions, type SalesCard, type SalesPatch } from './api';

import { ProposalForm } from './ProposalForm';
import { displayAmount, readAmount, readTerm } from './terms';

const labels = { amount: 'Сумма', termMonths: 'Срок', purposeDescription: 'Описание цели' };
type Proposal = Awaited<ReturnType<ReturnType<typeof useSalesActions>['propose']>>;

function patchOf(proposal: Proposal): SalesPatch | null {
  if (proposal.question || !proposal.changes.length) return null;
  const patch: SalesPatch = { version: proposal.version };
  for (const { field, after } of proposal.changes) {
    if (field === 'purposeDescription') patch.purposeDescription = after;
    else if (field === 'amount' || field === 'termMonths') {
      const value = field === 'amount' ? readAmount(after) : readTerm(after);
      if (value == null) return null;
      patch[field] = value;
    } else return null;
  }
  return patch;
}

function displayValue(field: string, value: string | null) {
  if (value == null || value === '') return 'Не заполнено';
  if (field === 'amount') return displayAmount(Number(value));
  if (field === 'termMonths') return formatMonths(Number(value));
  return value;
}

export function SalesAssistant({ card, onClose, onApplied }: { card: SalesCard; onClose: () => void; onApplied: () => void }) {
  const actions = useSalesActions(card.id);
  const propose = useMutation({ mutationFn: actions.propose });
  const save = useMutation({ mutationFn: actions.save, onSuccess: onApplied });
  const proposal = propose.data;
  const patch = proposal && patchOf(proposal);
  const stale = proposal && proposal.version !== card.version;
  return <Card title='ИИ-помощник'>
    <div className='sc-stack'>
      <ProposalForm busy={save.isPending || propose.isPending} saving={save.isPending}
        request={propose.mutateAsync} clear={() => { propose.reset(); save.reset(); }} close={onClose} />
      {propose.error && <ErrorPlate error={propose.error} title='Не удалось подготовить предложение' />}
      {proposal && !proposal.question && <div className='sc-stack' aria-live='polite'>
        <strong>{proposal.source === 'TEMPLATE' ? 'Предложение по шаблону' : 'Предложение ИИ'}</strong>
        {proposal.changes.map((item) => <div key={item.field}>
          <strong>{labels[item.field]}</strong>
          <div>{displayValue(item.field, item.before)} → {displayValue(item.field, item.after)}</div>
          <small>Источник: {item.source}</small>
        </div>)}
        {!proposal.changes.length && <p>Изменений для черновика нет.</p>}
        {stale && <p>Заявка изменилась. Запросите новое предложение.</p>}
        <div className='sc-row'>
          <Button view='accent' loading={save.isPending} disabled={!patch || stale || propose.isPending}
            onClick={() => { if (patch && !stale) save.mutate(patch); }}>Применить в черновик</Button>
          <Button view='secondary' disabled={save.isPending} onClick={onClose}>Отклонить</Button>
        </div>
      </div>}
      {save.error && <ErrorPlate error={save.error} title='Правки не применены' />}
    </div>
  </Card>;
}
