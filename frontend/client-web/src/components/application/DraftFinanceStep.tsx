import { Input } from '@alfalab/core-components-input';
import { Typography } from '@alfalab/core-components-typography';
import { Card, type ApplicationForm, type ApplicationView, type DocumentView } from '@smartcredit/shared';
import { DocumentList, DocumentUpload } from '../Documents';
import { MoneyField } from '../MoneyField';

interface Props {
  app: ApplicationView;
  finance: ApplicationForm['finance'];
  problemFor: (field: string) => string | undefined;
  onFinanceChange: (finance: NonNullable<ApplicationForm['finance']>) => void;
  onDocumentUploaded: (document: DocumentView) => void;
  onDocumentApply: (document: DocumentView) => void;
}

export function DraftFinanceStep({
  app, finance, problemFor, onFinanceChange, onDocumentUploaded, onDocumentApply,
}: Props) {
  return (
    <>
      <Card title='Подтверждающий документ'>
        <Typography.Text view='primary-medium' color='secondary'>
          Приложите отчёт о финансовых результатах или декларацию по УСН — распознаем цифры и подставим их в заявку.
          Тогда банку не придётся запрашивать документы отдельно.
        </Typography.Text>
        <DocumentUpload appId={app.id} onUploaded={onDocumentUploaded} />
        <DocumentList app={app} onApply={onDocumentApply} />
      </Card>
      <Card title='Финансы бизнеса'>
        <Typography.Text view='primary-medium' color='secondary'>
          Достаточно примерных цифр за последний год — банк сверит их с данными ФНС и отчётностью.
        </Typography.Text>
        <div className='sc-grid sc-grid--2'>
          <MoneyField
            label='Выручка за год'
            value={finance?.annualRevenue}
            error={problemFor('form.finance.annualRevenue')}
            onChange={(value) => onFinanceChange({ annualRevenue: value })}
          />
          <MoneyField
            label='Чистая прибыль за год'
            value={finance?.netProfit}
            onChange={(value) => onFinanceChange({ netProfit: value })}
          />
          <MoneyField
            label='Платежи по текущим кредитам в месяц'
            value={finance?.monthlyLoanPayments}
            hint='Укажите 0, если кредитов нет'
            error={problemFor('form.finance.monthlyLoanPayments')}
            onChange={(value) => onFinanceChange({ monthlyLoanPayments: value })}
          />
          <Input
            label='Сотрудников'
            block
            inputMode='numeric'
            value={finance?.employees?.toString() ?? ''}
            onChange={(_, { value }) => {
              const digits = value.replace(/\D/g, '');
              const count = digits ? Number(digits) : null;
              onFinanceChange({ employees: count !== null && Number.isSafeInteger(count) ? count : null });
            }}
          />
        </div>
      </Card>
    </>
  );
}
