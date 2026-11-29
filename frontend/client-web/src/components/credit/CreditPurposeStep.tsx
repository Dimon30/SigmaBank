import { Button } from '@alfalab/core-components-button';
import { Textarea } from '@alfalab/core-components-textarea';
import { AiNote, Card, ErrorPlate, formatMoney, formatMonths, Loading } from '@smartcredit/shared';
import type { CreditSelection } from '../../hooks/useCreditSelection';

export function CreditPurposeStep({ selection }: { selection: CreditSelection }) {
  const { purposes, purpose, setPurpose, description, setDescription, parse, understand } = selection;
  const customPurpose = purpose === 'OTHER';
  const descriptionLabel = customPurpose ? 'Укажите свою цель кредита' : 'Опишите задачу своими словами (необязательно)';
  return (
        <Card title='1. На что нужны деньги?'>
          {purposes.isLoading && <Loading />}
          {purposes.error && <div className='sc-stack'>
            <ErrorPlate error={purposes.error} title='Не удалось загрузить варианты целей' />
            <Button view='secondary' size={40} loading={purposes.isFetching} onClick={() => void purposes.refetch()}>
              Повторить загрузку целей
            </Button>
          </div>}
          <div className='sc-tiles'>
            {purposes.data?.map((p) => (
              <button
                key={p.code}
                type='button'
                className={`sc-tile ${purpose === p.code ? 'sc-tile--active' : ''}`}
                aria-pressed={purpose === p.code}
                onClick={() => setPurpose(p.code)}
              >
                <span className='sc-tile__title'>{p.title}</span>
                <span className='sc-tile__hint'>{p.hint}</span>
              </button>
            ))}
          </div>
          <Textarea
            label={descriptionLabel}
            aria-label={descriptionLabel}
            required={customPurpose}
            block
            minRows={2}
            maxLength={2000}
            value={description}
            onChange={(_, { value }) => setDescription(value)}
          />
          <div className='sc-row'>
            <Button view='secondary' size={40} disabled={description.trim().length < 3} loading={parse.isPending} onClick={understand}>
              Разобрать описание
            </Button>
            {parse.data && (parse.data.purpose || parse.data.amount || parse.data.termMonths
              ? <span className='sc-muted sc-small'>
                  Заполнили: {[parse.data.purposeTitle, parse.data.amount ? formatMoney(parse.data.amount) : null, parse.data.termMonths ? formatMonths(parse.data.termMonths) : null].filter(Boolean).join(', ')}
                </span>
              : <p className='sc-error-message'>Не получилось понять задачу — выберите цель и сумму ниже</p>
            )}
            {parse.data && <AiNote source={parse.data.source} model={null} role='client' />}
          </div>
          {parse.error && <ErrorPlate error={parse.error} />}
        </Card>
  );
}
