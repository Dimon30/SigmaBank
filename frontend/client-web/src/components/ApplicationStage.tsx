import { Card, type ApplicationStatus, type ApplicationView } from '@smartcredit/shared';
import { ProgressTracker } from './Progress';

import { StatusExplanation } from './application/StatusExplanation';

const stageMessages: Record<ApplicationStatus, { title: string; description?: string }> = {
  DRAFT: { title: 'Заполните заявку перед отправкой' },
  SUBMITTED: {
    title: 'Регистрируем заявку в банке',
    description: 'Заявка получена. Передаём её на проверку данных и документов.',
  },
  CHECKING: {
    title: 'Проверяем заявку и документы',
    description: 'Проверяем полноту заполнения и соответствие данных в заявке приложенным документам.',
  },
  ENRICHMENT: {
    title: 'Получаем сведения о вашем бизнесе',
    description: 'Запрашиваем данные из реестров, налоговой службы и бюро кредитных историй, а также обороты по счёту.',
  },
  SCORING: {
    title: 'Оцениваем финансовое состояние бизнеса',
    description: 'Анализируем выручку, долговую нагрузку и кредитную историю. Рассчитываем доступные условия кредита.',
  },
  MANUAL_REVIEW: {
    title: 'Специалист банка рассматривает заявку',
    description: 'Кредитный аналитик изучает документы и результаты проверок, чтобы принять решение по заявке.',
  },
  INFO_REQUESTED: { title: 'Нужно уточнить данные по заявке' },
  APPROVED: { title: 'Кредит одобрен — проверьте условия' },
  COUNTER_OFFER: { title: 'Банк предложил другие условия кредита' },
  OFFER_ACCEPTED: { title: 'Осталось подписать кредитный договор' },
  SIGNED: {
    title: 'Перечисляем деньги на расчётный счёт',
    description: 'Договор подписан. Оформляем выдачу кредита; статус обновится после зачисления средств.',
  },
  ISSUED: { title: 'Деньги зачислены на расчётный счёт' },
  REJECTED: { title: 'Рассмотрение завершено: кредит не одобрен' },
  DECLINED: { title: 'Заявка закрыта после отказа от предложения' },
  CANCELLED: { title: 'Рассмотрение заявки прекращено' },
};

const completed = new Set<ApplicationStatus>(['ISSUED', 'REJECTED', 'DECLINED', 'CANCELLED']);

export function ApplicationStage({ app }: { app: ApplicationView }) {
  const message = stageMessages[app.status];
  const label = completed.has(app.status) ? 'ЭТАП ЗАВЕРШЁН' : app.stage.actionRequired ? 'ВАШ СЛЕДУЮЩИЙ ШАГ' : 'СЕЙЧАС В РАБОТЕ';
  return (
    <Card className={`sc-stage sigma-stage ${app.stage.actionRequired ? 'sc-stage--action' : ''}`}>
      <div aria-live='polite' aria-atomic='true'>
        <div key={app.status} className='sigma-stage-message'>
          <div className='sigma-eyebrow'>{label}</div>
          <h2 className='sigma-stage-title'>{message.title}</h2>
          <p className='sigma-stage-description'>{message.description ?? app.stage.description}</p>
          {app.stage.nextStep && <p className='sigma-stage-next'>{app.stage.nextStep}</p>}
        </div>
      </div>
      <ProgressTracker steps={app.progress} />
      <StatusExplanation key={app.id + ':' + app.version} id={app.id} />
    </Card>
  );
}
