import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { Card, Fact, formatMoney, type ApplicationView, type PurposeCode } from '@smartcredit/shared';
import type { LocalDraft } from '../../hooks/useDraftAutosave';
import { MoneyField } from '../MoneyField';

interface Props {
  draft: LocalDraft;
  productOptions: { key: string; content: string }[];
  purposeOptions: { key: PurposeCode; content: string }[];
  termOptions: { key: string; content: string }[];
  amountHint?: string | undefined;
  estimate: ApplicationView['estimate'];
  productTerms?: string | undefined;
  problemFor: (field: string) => string | undefined;
  onProductChange: (code: string) => void;
  onPurposeChange: (code: PurposeCode) => void;
  onAmountChange: (amount: number | null) => void;
  onTermChange: (months: number) => void;
  onDescriptionChange: (description: string) => void;
  onInputProblem: (field: string, message: string | undefined) => void;
}

export function DraftTermsStep({
  draft, productOptions, purposeOptions, termOptions, amountHint, estimate, productTerms, problemFor,
  onProductChange, onPurposeChange, onAmountChange, onTermChange, onDescriptionChange, onInputProblem,
}: Props) {
  const customPurpose = draft.purpose === 'OTHER';
  const descriptionLabel = customPurpose ? 'Укажите свою цель кредита' : 'Задача своими словами (необязательно)';
  return (
    <Card title='Условия кредита'>
      <div className='sc-grid sc-grid--2'>
        <Select
          label='Продукт'
          block
          options={productOptions}
          selected={draft.productCode}
          error={problemFor('productCode')}
          onChange={({ selected }) => selected && onProductChange(selected.key)}
        />
        <Select
          label='Цель'
          block
          options={purposeOptions}
          selected={draft.purpose}
          error={problemFor('purpose')}
          onChange={({ selected }) => {
            const option = purposeOptions.find(p => p.key === selected?.key);
            if (option) onPurposeChange(option.key);
          }}
        />
        <MoneyField
          label='Сумма'
          precision={2}
          value={draft.amount}
          error={problemFor('amount')}
          onValidationChange={(message) => onInputProblem('amount', message)}
          hint={amountHint}
          onChange={onAmountChange}
        />
        <Select
          label='Срок'
          block
          options={termOptions}
          selected={draft.termMonths ? String(draft.termMonths) : null}
          error={problemFor('termMonths')}
          onChange={({ selected }) => {
            const option = termOptions.find((candidate) => candidate.key === selected?.key);
            const months = option ? Number(option.key) : Number.NaN;
            if (Number.isSafeInteger(months) && months > 0) onTermChange(months);
          }}
        />
      </div>
      <Textarea
        label={descriptionLabel}
        aria-label={descriptionLabel}
        required={customPurpose}
        block
        minRows={2}
        maxLength={2000}
        value={draft.purposeDescription}
        error={problemFor('purposeDescription')}
        onChange={(_, { value }) => onDescriptionChange(value)}
      />
      {estimate && (
        <div className='sc-estimate'>
          <Fact label='Платёж в месяц (предварительно)'>{formatMoney(estimate.monthlyPayment)}</Fact>
          <Fact label='Ставка от'>{estimate.rate}%</Fact>
          <Fact label='Переплата ≈'>{formatMoney(estimate.overpayment)}</Fact>
        </div>
      )}
      {productTerms && (
        <Typography.Text view='primary-small' color='secondary'>
          {productTerms}
        </Typography.Text>
      )}
    </Card>
  );
}
