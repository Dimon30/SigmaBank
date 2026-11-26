import { ErrorPlate, Page } from '@smartcredit/shared';
import { useCreditSelection } from '../hooks/useCreditSelection';
import { CreditPurposeStep } from '../components/credit/CreditPurposeStep';
import { CreditTermsStep } from '../components/credit/CreditTermsStep';
import { CreditRecommendations } from '../components/credit/CreditRecommendations';

export function CreditPage() {
  const selection = useCreditSelection();
  return (
    <div className='sigma-credit'><Page title='Кредит для бизнеса. Под ваши задачи.' subtitle='Три вопроса — и мы покажем подходящие продукты с расчётом платежа'>
      <div className='sc-stack'>
        {selection.inputOptions.error && <ErrorPlate error={selection.inputOptions.error} />}
        <CreditPurposeStep selection={selection} />
        <CreditTermsStep selection={selection} />
        {selection.recommend.error && <ErrorPlate error={selection.recommend.error} />}
        {selection.createDraft.error && <ErrorPlate error={selection.createDraft.error} title='Не удалось создать заявку' />}
        <CreditRecommendations selection={selection} />
      </div>
    </Page></div>
  );
}
