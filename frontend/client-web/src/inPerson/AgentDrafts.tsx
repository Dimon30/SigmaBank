import { Card, Fact, formatDateTime, type InPersonDraftView } from '@smartcredit/shared';
import { useProducts } from '../api';
import { formatCommission, referralNumber, stages, tariffText } from '../referrals/presentation';
import type { Referral } from '../referrals/api';
import { DraftDetails } from './DraftDetails';

const draftStages: Record<InPersonDraftView['status'], string> = {
  PENDING: 'Ожидает клиента',
  ACCEPTED: 'Клиент начал оформление',
  DECLINED: 'Клиент отклонил черновик',
};

export function AgentDrafts({ drafts, referrals }: { drafts: InPersonDraftView[]; referrals: Referral[] | undefined }) {
  const products = useProducts(drafts.length > 0);
  const referralById = new Map(referrals?.map(item => [item.id, item]));
  return <Card title='Очные черновики'>
    {drafts.length === 0 ? <p>Очных черновиков пока нет.</p> :
      <ul className='referral-list'>{drafts.map(draft => {
        const referral = draft.status === 'ACCEPTED' ? referralById.get(draft.id) : undefined;
        const stage = referral && stages[referral.stage];
        return <li key={draft.id} className='sc-stack'>
          <strong>{draft.purchaseOrder ? 'Заказ' : 'Черновик'} № {referralNumber(draft.id)}</strong>
          <span>ИНН {draft.inn} · {formatDateTime(draft.createdAt)}</span>
          <DraftDetails draft={draft} product={products.data?.find(p => p.code === draft.productCode)} />
          <Fact label='Статус'>{stage?.title ?? (draft.purchaseOrder && draft.status === 'PENDING' ? 'Ожидает директора' : draftStages[draft.status])}</Fact>
          {stage && <Fact label='Следующий шаг'>{referral?.stage === 'ISSUED' || referral?.stage === 'CLOSED'
            ? 'Оформление завершено.' : stage.next}</Fact>}
          {referral && <Fact label='Вознаграждение'>{referral.rewardStatus === 'ACCRUED' && referral.rewardRub != null
            ? 'Начислено ' + formatCommission(referral.rewardRub)
            : referral.rewardStatus === 'CANCELLED' ? 'Начисление отменено' : tariffText(referral)}</Fact>}
        </li>;
      })}</ul>}
  </Card>;
}
