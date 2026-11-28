import { ErrorPlate, Page } from '@smartcredit/shared';
import { Button } from '@alfalab/core-components-button';
import { useCreditSelection } from '../hooks/useCreditSelection';
import { CreditPurposeStep } from '../components/credit/CreditPurposeStep';
import { CreditTermsStep } from '../components/credit/CreditTermsStep';
import { CreditRecommendations } from '../components/credit/CreditRecommendations';

export function CreditPage() {
  const selection = useCreditSelection();
  return (
    <div className='sigma-credit'><Page title='Кредит для бизнеса. Под ваши задачи.' subtitle='Три вопроса — и мы покажем подходящие продукты с расчётом платежа'>
      <div className='sc-stack'>
        <CreditPurposeStep selection={selection} />
        <CreditTermsStep selection={selection} />
        {selection.createDraft.error && <div className='sc-stack'>
          <ErrorPlate error={selection.createDraft.error} title='Не удалось создать заявку' />
          <Button view='secondary' size={40} loading={selection.createDraft.isPending} onClick={selection.retryCreateDraft}>
            Повторить создание заявки
          </Button>
        </div>}
        <CreditRecommendations selection={selection} />
      </div>
    </Page></div>
  );
}
