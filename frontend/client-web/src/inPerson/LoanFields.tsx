import { formatMoney, formatMonths, type ProductView, type PurposeCode } from '@smartcredit/shared';
import { MoneyField } from '../components/MoneyField';

export type LoanFieldsValue = {
  productCode: string;
  purpose: PurposeCode | '';
  amount: number | null;
  termMonths: number | null;
};

export const emptyLoan: LoanFieldsValue = { productCode: '', purpose: '', amount: null, termMonths: null };

export function LoanFields({ products, value, onChange, showAmount = true, fixedProduct = false }: {
  products: ProductView[];
  showAmount?: boolean;
  fixedProduct?: boolean;
  value: LoanFieldsValue;
  onChange: (next: LoanFieldsValue) => void;
}) {
  const product = products.find(item => item.code === value.productCode);
  const invalidAmount = value.amount != null && product && (value.amount < product.minAmount || value.amount > product.maxAmount);
  const changeProduct = (code: string) => {
    const next = products.find(item => item.code === code);
    onChange({
      productCode: code,
      purpose: next?.purposes.length === 1 ? next.purposes[0]?.code ?? '' : '',
      amount: value.amount,
      termMonths: next?.termOptions.length === 1 ? next.termOptions[0] ?? null : null,
    });
  };
  return <>
    <label className='in-person-field'>Кредитный продукт
      <select required disabled={fixedProduct} value={value.productCode} onChange={e => changeProduct(e.target.value)}>
        <option value='' disabled>Выберите продукт</option>
        {products.map(p => <option key={p.code} value={p.code}>{p.name}</option>)}
      </select>
    </label>
    <label className='in-person-field'>Цель кредита
      <select required disabled={!product || fixedProduct} value={value.purpose} onChange={e => {
        const purpose = product?.purposes.find(item => item.code === e.target.value);
        if (purpose) onChange({ ...value, purpose: purpose.code });
      }}>
        <option value='' disabled>Выберите цель</option>
        {product?.purposes.map(p => <option key={p.code} value={p.code}>{p.title}</option>)}
      </select>
    </label>
    <div className='in-person-terms'>
      {showAmount && <MoneyField label='Сумма кредита' value={value.amount} onChange={amount => onChange({ ...value, amount })}
        hint={product ? 'От ' + formatMoney(product.minAmount) + ' до ' + formatMoney(product.maxAmount) : undefined}
        error={invalidAmount ? 'Укажите сумму в пределах выбранного продукта' : undefined} />}
      <label className='in-person-field'>Срок кредита
        <select required disabled={!product} value={value.termMonths ?? ''}
          onChange={e => onChange({ ...value, termMonths: Number(e.target.value) })}>
          <option value='' disabled>Выберите срок</option>
          {product?.termOptions.map(term => <option key={term} value={term}>{formatMonths(term)}</option>)}
        </select>
      </label>
    </div>
  </>;
}
