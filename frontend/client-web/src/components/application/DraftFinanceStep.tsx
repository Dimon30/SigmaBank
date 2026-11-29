import { Input } from '@alfalab/core-components-input';
import { useEffect, useRef, useState } from 'react';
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
  onInputProblem: (field: string, message: string | undefined) => void;
}

export function DraftFinanceStep({
  app, finance, problemFor, onFinanceChange, onDocumentUploaded, onDocumentApply, onInputProblem,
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
            onValidationChange={(message) => onInputProblem('form.finance.annualRevenue', message)}
            onChange={(value) => onFinanceChange({ annualRevenue: value })}
          />
          <MoneyField
            label='Чистая прибыль за год'
            hint='Необязательно. Если был убыток, укажите сумму со знаком минус'
            value={finance?.netProfit}
            allowNegative
            error={problemFor('form.finance.netProfit')}
            onValidationChange={(message) => onInputProblem('form.finance.netProfit', message)}
            onChange={(value) => onFinanceChange({ netProfit: value })}
          />
          <MoneyField
            label='Платежи по текущим кредитам в месяц'
            value={finance?.monthlyLoanPayments}
            hint='Укажите 0, если кредитов нет'
            error={problemFor('form.finance.monthlyLoanPayments')}
            onValidationChange={(message) => onInputProblem('form.finance.monthlyLoanPayments', message)}
            onChange={(value) => onFinanceChange({ monthlyLoanPayments: value })}
          />
          <EmployeesField value={finance?.employees} error={problemFor('form.finance.employees')}
            onChange={(employees) => onFinanceChange({ employees })}
            onValidationChange={(message) => onInputProblem('form.finance.employees', message)} />
        </div>
      </Card>
    </>
  );
}

function EmployeesField({ value, error, onChange, onValidationChange }: {
  value: number | null | undefined;
  error: string | undefined;
  onChange: (value: number | null) => void;
  onValidationChange: (message: string | undefined) => void;
}) {
  const [text, setText] = useState(value?.toString() ?? '');
  const focused = useRef(false);
  useEffect(() => { if (!focused.current) setText(value?.toString() ?? ''); }, [value]);
  return <Input label='Сотрудников' hint='Необязательно. Укажите целое число' block inputMode='numeric' value={text} error={error}
    onFocus={() => { focused.current = true; }} onBlur={() => { focused.current = false; }}
    onChange={(_, { value: next }) => {
      setText(next);
      const valid = /^\d+$/.test(next) && Number.isSafeInteger(Number(next)) && Number(next) <= 2_147_483_647;
      onValidationChange(next.trim() && !valid ? 'Число сотрудников — целое неотрицательное число' : undefined);
      onChange(valid ? Number(next) : null);
    }} />;
}
