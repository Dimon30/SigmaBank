import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { formatMoney, formatMonths, type Recommendation } from '@smartcredit/shared';
import type { CreditSelection } from '../../hooks/useCreditSelection';

export function CreditRecommendationCard({ recommendation: r, selection }: { recommendation: Recommendation; selection: CreditSelection }) {
  const { createDraft, apply } = selection;
  return (
                <article className={`sc-offer ${r.recommended ? 'sc-offer--best' : ''} ${r.available ? '' : 'sc-offer--off'}`}>
                  <div className='sc-offer__head'>
                    <div>
                      {r.recommended && <span className='sc-offer__badge'>Рекомендуем</span>}
                      <Typography.Title tag='h3' view='xsmall' font='system' weight='bold'>
                        {r.product.name}
                      </Typography.Title>
                      <Typography.Text view='primary-small' color='secondary'>
                        {r.product.tagline}
                      </Typography.Text>
                    </div>
                    <div className='sc-offer__payment'>
                      <span className='sc-muted'>
                        {r.product.repayment === 'INTEREST_ONLY' ? 'Проценты в месяц' : 'Платёж в месяц'}
                      </span>
                      <strong>{formatMoney(r.monthlyPayment)}</strong>
                      <span className='sc-muted'>ставка от {r.product.rateFrom}%</span>
                    </div>
                  </div>
                  <div className='sc-offer__terms'>
                    <span>{formatMoney(r.amount)}</span>
                    <span>{formatMonths(r.termMonths)}</span>
                    <span>переплата ≈ {formatMoney(r.overpayment)}</span>
                  </div>
                  <ul className='sc-checklist'>
                    {r.reasons.map((x) => (
                      <li key={x} className='sc-checklist__ok'>
                        {x}
                      </li>
                    ))}
                    {r.warnings.map((x) => (
                      <li key={x} className='sc-checklist__warn'>
                        {x}
                      </li>
                    ))}
                  </ul>
                  {r.unavailableReason && (
                    <Plate view='attention' title='Сейчас недоступен'>
                      {r.unavailableReason}
                    </Plate>
                  )}
                  <div className='sc-row'>
                    <Button
                      view={r.recommended ? 'accent' : 'secondary'}
                      disabled={!r.available || createDraft.isPending}
                      loading={createDraft.isPending && createDraft.variables?.productCode === r.product.code}
                      onClick={() => apply(r)}
                    >
                      Оформить заявку
                    </Button>
                  </div>
                </article>
  );
}
