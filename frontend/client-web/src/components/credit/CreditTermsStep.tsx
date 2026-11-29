import { Button } from '@alfalab/core-components-button';
import { Select } from '@alfalab/core-components-select';
import { Card, ErrorPlate, formatMoney, formatMonths } from '@smartcredit/shared';
import { MoneyField } from '../MoneyField';
import type { CreditSelection } from '../../hooks/useCreditSelection';
import { selectableTerms } from './termOptions';

export function CreditTermsStep({ selection }: { selection: CreditSelection }) {
  const { amount, setAmount, term, setTerm, canSearch, recommend, search, purpose, inputOptions } = selection;
  const terms = selectableTerms(inputOptions.data?.termOptions ?? [], term);
  const limits = inputOptions.data;
  let amountError: string | undefined;
  if (limits && amount != null) {
    if (amount > limits.maxAmount) amountError = `Максимальная сумма запроса — ${formatMoney(limits.maxAmount)}.`;
    if (amount < limits.minAmount) amountError = `Минимальная сумма запроса — ${formatMoney(limits.minAmount)}.`;
  }
  return (
        <Card title='2. Сколько и на какой срок?'>
          {inputOptions.error && <div className='sc-stack'>
            <ErrorPlate error={inputOptions.error} title='Не удалось загрузить лимиты суммы и срока' />
            <Button view='secondary' size={40} loading={inputOptions.isFetching} onClick={() => void inputOptions.refetch()}>
              Повторить загрузку условий
            </Button>
          </div>}
          <div className='sc-grid sc-grid--2'>
            <MoneyField
              label='Сумма'
              value={amount}
              onChange={setAmount}
              error={amountError}
              hint={limits ? `От ${formatMoney(limits.minAmount)} до ${formatMoney(limits.maxAmount)}. Например: 1 500 000 или 1,5 млн` : 'Загружаем ограничения запроса…'}
            />
            <Select
              label='Срок'
              block
              options={terms.map((t) => ({ key: String(t), content: formatMonths(t) }))}
              selected={String(term)}
              onChange={({ selected }) => {
                const option = terms.find((candidate) => String(candidate) === selected?.key);
                if (option !== undefined && Number.isSafeInteger(option) && option > 0) setTerm(option);
              }}
            />
          </div>
          <div className='sc-row'>
            <Button view='accent' disabled={!canSearch} loading={recommend.isPending} onClick={search}>
              Подобрать
            </Button>
            {!purpose && <span className='sc-muted'>Выберите цель, чтобы подобрать продукты</span>}
          </div>
        </Card>
  );
}
