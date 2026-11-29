import { Button } from '@alfalab/core-components-button';
import { Card } from '@smartcredit/shared';
import type { MeetingRole } from './purchaseOrder';

export function MeetingInstructions({ role, onNext }: { role: MeetingRole; onNext: () => void }) {
  const order = role === 'purchaser';
  return <Card title={order ? 'Что передать директору' : 'Что сказать клиенту'}>
    <p role='status' className='in-person-success'>{order ? 'Заказ сохранён для директора.' : 'Черновик создан.'}</p>
    <ol className='in-person-instructions'>
      <li>Откройте SigmaBank самостоятельно и войдите в кабинет своей компании. Если вы впервые в банке, выберите «Зарегистрироваться в SigmaBank».</li>
      <li>После подтверждения полномочий банком откройте «Мои заявки» → «Возможные заявки».</li>
      <li>{order ? 'Сверьте предмет заказа, цену, собственные средства и условия кредита.' : 'Проверьте условия.'} Выберите «Продолжить оформление» и отправьте заявку в банк из своего кабинета.</li>
    </ol>
    <div><Button view='accent' onClick={onNext}>Начать следующую встречу</Button></div>
  </Card>;
}
