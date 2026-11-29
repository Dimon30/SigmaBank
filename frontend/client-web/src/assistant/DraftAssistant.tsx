import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, Card, ErrorPlate, formatMonths, unwrap, useAuth, formDraftKey, removeFormDraft, type ApiClient } from '@smartcredit/shared';
import { useSaveDraft, type DraftPatch } from '../api';

import { ProposalForm } from './ProposalForm';
import { displayAmount, readAmount, readTerm } from './terms';

const labels = { amount: 'Сумма', termMonths: 'Срок', purposeDescription: 'Описание цели' };
const proposalFor = (api: ApiClient, id: string, text: string) => unwrap(api.POST(
  '/api/v1/client/applications/{id}/assistant/proposal', { params: { path: { id } }, body: { text } },
));
type Proposal = Awaited<ReturnType<typeof proposalFor>>;

function patchOf(proposal: Proposal): DraftPatch | null {
  if (proposal.question || !proposal.changes.length) return null;
  const patch: DraftPatch = {};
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

export function DraftAssistant({ id, version, savePending, onClose, onApplied }: {
  id: string; version: number; savePending: () => Promise<number | null>; onClose: () => void; onApplied: () => void;
}) {
  const { api, draftScope } = useAuth();
  const cache = useQueryClient();
  const saveDraft = useSaveDraft(id);
  const refresh = () => cache.invalidateQueries({ queryKey: ['application', id] });
  const propose = useMutation({
    mutationFn: async (text: string) => {
      if (await savePending() == null) throw new Error('Сначала сохраните изменения в форме заявки.');
      return proposalFor(api, id, text);
    },
    onSuccess: (result) => { if (result.version !== version) void refresh(); },
  });
  const save = useMutation({
    mutationFn: async (confirmed: { version: number; patch: DraftPatch }) => {
      const current = await savePending();
      if (current == null) throw new Error('Сначала сохраните изменения в форме заявки.');
      if (current !== confirmed.version) throw new ApiError(409, 'VERSION_CONFLICT', 'Условия изменились. Запросите предложение ещё раз.');
      return saveDraft.mutateAsync(confirmed);
    },
    onError: (error) => { if (error instanceof ApiError && error.status === 409) void refresh(); },
    onSuccess: () => { removeFormDraft(formDraftKey(draftScope, 'assistant:' + id)); onApplied(); },
  });
  const proposal = propose.data;
  const patch = proposal && patchOf(proposal);
  const stale = proposal && proposal.version !== version;
  return <Card title='ИИ-помощник'>
    <div className='sc-stack'>
      <ProposalForm id={id} busy={save.isPending || propose.isPending} saving={save.isPending}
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
            onClick={() => { if (proposal && patch && !stale) save.mutate({ version: proposal.version, patch }); }}>Применить в черновик</Button>
          <Button view='secondary' disabled={save.isPending} onClick={onClose}>Отклонить</Button>
        </div>
      </div>}
      {save.error && <ErrorPlate error={save.error} title='Правки не применены' />}
    </div>
  </Card>;
}
