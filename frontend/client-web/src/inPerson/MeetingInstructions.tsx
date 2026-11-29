import { Button } from '@alfalab/core-components-button';
import { Card, type InPersonDraftView } from '@smartcredit/shared';
import { referralNumber } from '../referrals/presentation';

export function MeetingInstructions({ draft, onNext }: { draft: InPersonDraftView; onNext: () => void }) {
  return <Card title='Что передать клиенту'>
    <p role='status' className='in-person-success'>Заказ сохранён для компании.</p>
    <p>Заказ № {referralNumber(draft.id)} · ИНН {draft.inn}</p>
    <ol className='in-person-instructions'>
      <li>Войдите в кабинет компании с этим ИНН. Если вы впервые в SigmaBank, укажите тот же ИНН при регистрации.</li>
      <li>После подтверждения полномочий банком откройте «Мои заявки» → «Возможные заявки».</li>
      <li>Сверьте предмет заказа, цену, собственные средства и условия кредита. Выберите «Продолжить оформление» и отправьте заявку в банк из своего кабинета.</li>
    </ol>
    <div><Button view='accent' onClick={onNext}>Начать следующую встречу</Button></div>
  </Card>;
}
