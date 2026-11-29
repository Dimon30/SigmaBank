import { formatMoney } from '../../../../shared/src/format.ts';
import type { FieldProblem, ProductView } from '@smartcredit/shared';
import type { LocalDraft } from '../../hooks/useDraftAutosave';

export function stepOf(field: string): number {
  if (field.startsWith('form.finance') || field === 'documents') return 1;
  if (field.startsWith('form.collateral') || field.startsWith('form.guarantee')) return 2;
  if (field === 'bkiConsent' || field.startsWith('form.confirmations')) return 3;
  return 0;
}

const finite = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value) && Math.abs(value) <= Number.MAX_SAFE_INTEGER;

export function validateDraft(draft: LocalDraft, product: ProductView | undefined): FieldProblem[] {
  const problems: FieldProblem[] = [];
  const add = (field: string, message: string) => problems.push({ field, message });
  if (!product) add('productCode', 'Выберите кредитный продукт');
  if (!finite(draft.amount) || draft.amount <= 0) add('amount', 'Укажите сумму кредита больше нуля');
  else if (product && (draft.amount < product.minAmount || draft.amount > product.maxAmount)) add('amount', `Сумма по продукту — от ${formatMoney(product.minAmount)} до ${formatMoney(product.maxAmount)}`);
  if (!Number.isSafeInteger(draft.termMonths) || (draft.termMonths ?? 0) <= 0) add('termMonths', 'Выберите срок кредита');
  else if (product && draft.termMonths != null && (draft.termMonths < product.minTermMonths || draft.termMonths > product.maxTermMonths)) add('termMonths', `Срок по продукту — от ${product.minTermMonths} до ${product.maxTermMonths} мес.`);
  if (!draft.purpose) add('purpose', 'Выберите цель кредита');
  else if (product && !product.purposes.some(item => item.code === draft.purpose)) add('purpose', 'Эта цель не подходит выбранному продукту');
  if (draft.purpose === 'OTHER' && !draft.purposeDescription.trim()) add('purposeDescription', 'Укажите свою цель кредита');
  else if (draft.purposeDescription.length > 2000) add('purposeDescription', 'Описание — не длиннее 2000 символов');

  const finance = draft.form.finance;
  if (!finite(finance?.annualRevenue) || finance.annualRevenue <= 0) add('form.finance.annualRevenue', 'Укажите выручку за год больше нуля');
  if (!finite(finance?.monthlyLoanPayments) || finance.monthlyLoanPayments < 0) add('form.finance.monthlyLoanPayments', 'Укажите платежи по кредитам: 0, если кредитов нет');
  if (finance?.netProfit != null && !finite(finance.netProfit)) add('form.finance.netProfit', 'Укажите прибыль или убыток числом');
  if (finance?.employees != null && (!Number.isInteger(finance.employees) || finance.employees < 0 || finance.employees > 2_147_483_647)) add('form.finance.employees', 'Число сотрудников — целое неотрицательное число');

  const collateral = draft.form.collateral;
  const hasCollateral = collateral?.type != null || collateral?.value != null || Boolean(collateral?.description?.trim());
  if (product?.collateral === 'REQUIRED' || (product?.collateral === 'OPTIONAL' && hasCollateral)) {
    if (!collateral?.type || !['EQUIPMENT', 'VEHICLE', 'REAL_ESTATE'].includes(collateral.type)) add('form.collateral.type', 'Выберите, что будет в залоге');
    if (!finite(collateral?.value) || collateral.value <= 0) add('form.collateral.value', 'Укажите стоимость залога больше нуля');
  }
  if (product?.collateral !== 'NONE' && (collateral?.description?.length ?? 0) > 2000) add('form.collateral.description', 'Описание залога — не длиннее 2000 символов');
  if (product?.guaranteeRequired && !draft.form.guarantee?.ownerGuarantee) add('form.guarantee.ownerGuarantee', 'Подтвердите готовность собственника стать поручителем');
  if (!draft.bkiConsent) add('bkiConsent', 'Дайте согласие на запрос кредитной истории');
  if (!draft.form.confirmations?.dataAccurate) add('form.confirmations.dataAccurate', 'Подтвердите достоверность сведений');
  return problems;
}
