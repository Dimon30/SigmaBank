import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { Card, Fact, formatMoney, type ApplicationView, type PurposeCode } from '@smartcredit/shared';
import type { LocalDraft } from '../../hooks/useDraftAutosave';
import { MoneyField } from '../MoneyField';

interface Props {
  draft: LocalDraft;
  productOptions: { key: string; content: string }[];
  purposeOptions: { key: string; content: string }[];
  termOptions: { key: string; content: string }[];
  amountHint?: string;
  estimate: ApplicationView['estimate'];
  productTerms?: string;
  problemFor: (field: string) => string | undefined;
  onProductChange: (code: string) => void;
  onPurposeChange: (code: PurposeCode) => void;
  onAmountChange: (amount: number | null) => void;
  onTermChange: (months: number) => void;
  onDescriptionChange: (description: string) => void;
}

export function DraftTermsStep({
  draft, productOptions, purposeOptions, termOptions, amountHint, estimate, productTerms, problemFor,
  onProductChange, onPurposeChange, onAmountChange, onTermChange, onDescriptionChange,
}: Props) {
  return (
    <Card title='Условия кредита'>
      <div className='sc-grid sc-grid--2'>
        <Select
          label='Продукт'
          block
          options={productOptions}
          selected={draft.productCode ?? undefined}
          error={problemFor('productCode')}
          onChange={({ selected }) => selected && onProductChange(selected.key)}
        />
        <Select
          label='Цель'
          block
          options={purposeOptions}
          selected={draft.purpose ?? undefined}
          error={problemFor('purpose')}
          onChange={({ selected }) => selected && onPurposeChange(selected.key as PurposeCode)}
        />
        <MoneyField
          label='Сумма'
          value={draft.amount}
          error={problemFor('amount')}
          hint={amountHint}
          onChange={onAmountChange}
        />
        <Select
          label='Срок'
          block
          options={termOptions}
          selected={draft.termMonths ? String(draft.termMonths) : undefined}
          error={problemFor('termMonths')}
          onChange={({ selected }) => selected && onTermChange(Number(selected.key))}
        />
      </div>
      <Textarea
        label='Задача своими словами (необязательно)'
        aria-label='Задача своими словами (необязательно)'
        block
        minRows={2}
        maxLength={2000}
        value={draft.purposeDescription}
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
