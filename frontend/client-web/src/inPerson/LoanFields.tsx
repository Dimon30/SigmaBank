import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { formatMoney, formatMonths, type ProductView, type PurposeCode } from '@smartcredit/shared';
import { MoneyField } from '../components/MoneyField';

export type LoanFieldsValue = {
  productCode: string;
  purpose: PurposeCode | '';
  otherPurpose: string;
  amount: number | null;
  termMonths: number | null;
};

export const emptyLoan: LoanFieldsValue = { productCode: '', purpose: '', otherPurpose: '', amount: null, termMonths: null };

export function LoanFields({ products, value, onChange, showAmount = true }: {
  products: ProductView[];
  showAmount?: boolean;
  value: LoanFieldsValue;
  onChange: (next: LoanFieldsValue) => void;
}) {
  const product = products.find(item => item.code === value.productCode);
  const invalidAmount = value.amount != null && product && (value.amount < product.minAmount || value.amount > product.maxAmount);
  const purposeOptions = product?.purposes.map(p => ({ key: p.code, content: p.title })) ?? [];
  const changeProduct = (code: string) => {
    const next = products.find(item => item.code === code);
    if (!next || code === value.productCode) return;
    const standardPurposes = next.purposes.filter(p => p.code !== 'OTHER');
    onChange({
      productCode: code,
      purpose: standardPurposes.length === 1 ? standardPurposes[0]?.code ?? '' : '',
      otherPurpose: '',
      amount: value.amount,
      termMonths: next.termOptions.length === 1 ? next.termOptions[0] ?? null : null,
    });
  };
  return <>
    <div className='in-person-terms'>
      <Select block size={48} label='Кредитный продукт' options={products.map(p => ({ key: p.code, content: p.name }))}
        selected={value.productCode || null} onChange={({ selected }) => selected && changeProduct(selected.key)} />
      <Select block size={48} label='Цель кредита' disabled={!product} options={purposeOptions}
        selected={value.purpose || null} onChange={({ selected }) => {
          const purpose = purposeOptions.find(item => item.key === selected?.key);
          if (purpose && purpose.key !== value.purpose) onChange({ ...value, purpose: purpose.key, otherPurpose: '' });
        }} />
    </div>
    {value.purpose === 'OTHER' && <Textarea block label='Укажите свою цель кредита' aria-label='Укажите свою цель кредита'
      required minRows={2} maxLength={1000} value={value.otherPurpose}
      onChange={(_, { value: otherPurpose }) => onChange({ ...value, otherPurpose })} />}
    <div className='in-person-terms'>
      {showAmount && <MoneyField label='Сумма кредита' value={value.amount} onChange={amount => onChange({ ...value, amount })}
        hint={product ? 'От ' + formatMoney(product.minAmount) + ' до ' + formatMoney(product.maxAmount) : undefined}
        error={invalidAmount ? 'Укажите сумму в пределах выбранного продукта' : undefined} />}
      <Select block size={48} label='Срок кредита' disabled={!product}
        options={product?.termOptions.map(term => ({ key: String(term), content: formatMonths(term) })) ?? []}
        selected={value.termMonths !== null ? String(value.termMonths) : null} onChange={({ selected }) => {
          if (selected) onChange({ ...value, termMonths: Number(selected.key) });
        }} />
    </div>
  </>;
}
