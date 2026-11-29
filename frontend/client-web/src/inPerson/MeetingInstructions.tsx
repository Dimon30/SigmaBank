import { Button } from '@alfalab/core-components-button';
import { Card, type InPersonDraftView } from '@smartcredit/shared';
import { referralNumber } from '../referrals/presentation';

export function MeetingInstructions({ draft, onNext }: { draft: InPersonDraftView; onNext: () => void }) {
  const order = Boolean(draft.purchaseOrder);
  return <Card title={order ? 'Что передать директору' : 'Что сказать клиенту'}>
    <p role='status' className='in-person-success'>{order ? 'Заказ сохранён для директора.' : 'Черновик создан.'}</p>
    <p>{order ? 'Заказ' : 'Черновик'} № {referralNumber(draft.id)} · ИНН {draft.inn}</p>
    <ol className='in-person-instructions'>
      <li>Войдите в кабинет компании с этим ИНН. Если вы впервые в SigmaBank, укажите тот же ИНН при регистрации.</li>
      <li>После подтверждения полномочий банком откройте «Мои заявки» → «Возможные заявки».</li>
      <li>{order ? 'Сверьте предмет заказа, цену, собственные средства и условия кредита.' : 'Проверьте условия.'} Выберите «Продолжить оформление» и отправьте заявку в банк из своего кабинета.</li>
    </ol>
    <div><Button view='accent' onClick={onNext}>Начать следующую встречу</Button></div>
  </Card>;
}
