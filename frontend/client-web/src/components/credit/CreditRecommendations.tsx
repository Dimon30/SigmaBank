import { Plate } from '@alfalab/core-components-plate';
import { Card } from '@smartcredit/shared';
import type { CreditSelection } from '../../hooks/useCreditSelection';
import { CreditRecommendationCard } from './CreditRecommendationCard';

export function CreditRecommendations({ selection }: { selection: CreditSelection }) {
  const { recommend, recommendationsCurrent } = selection;
  return (<>
        {recommend.data && !recommendationsCurrent && !recommend.isPending && (
          <Plate view='attention' title='Условия изменились'>Подберите продукты заново, чтобы получить актуальный расчёт.</Plate>
        )}
        {recommend.data && recommendationsCurrent && (
          <Card title='3. Подходящие продукты'>
            {recommend.data.items.length === 0 && (
              <Plate view='attention' title='Подходящих продуктов нет'>
                Попробуйте другую цель или измените сумму и срок.
              </Plate>
            )}
            <div className='sc-stack'>
              {recommend.data.items.map((r) => (
                <CreditRecommendationCard key={r.product.code} recommendation={r} selection={selection} />
              ))}
            </div>
          </Card>
        )}
  </>);
}
