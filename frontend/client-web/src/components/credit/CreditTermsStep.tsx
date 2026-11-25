import { Button } from '@alfalab/core-components-button';
import { Select } from '@alfalab/core-components-select';
import { Card, formatMonths } from '@smartcredit/shared';
import { MoneyField } from '../MoneyField';
import type { CreditSelection } from '../../hooks/useCreditSelection';
import { TERMS } from './terms';

export function CreditTermsStep({ selection }: { selection: CreditSelection }) {
  const { amount, setAmount, term, setTerm, canSearch, recommend, search, purpose } = selection;
  return (
        <Card title='2. Сколько и на какой срок?'>
          <div className='sc-grid sc-grid--2'>
            <MoneyField label='Сумма' value={amount} onChange={setAmount} hint='До 500 млн ₽. Например: 1 500 000 или 1,5 млн' />
            <Select
              label='Срок'
              block
              options={TERMS.map((t) => ({ key: String(t), content: formatMonths(t) }))}
              selected={String(term)}
              onChange={({ selected }) => selected && setTerm(Number(selected.key))}
            />
          </div>
          {amount != null && amount > 500_000_000 && <p role='alert'>Максимальная сумма запроса — 500 млн ₽.</p>}
          <div className='sc-row'>
            <Button view='accent' disabled={!canSearch} loading={recommend.isPending} onClick={search}>
              Подобрать
            </Button>
            {!purpose && <span className='sc-muted'>Выберите цель, чтобы подобрать продукты</span>}
          </div>
        </Card>
  );
}
