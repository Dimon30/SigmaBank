import { Plate } from '@alfalab/core-components-plate';
import { Button } from '@alfalab/core-components-button';
import { Card } from '@smartcredit/shared';
import type { CreditSelection } from '../../hooks/useCreditSelection';
import { CreditRecommendationCard } from './CreditRecommendationCard';

export function CreditRecommendations({ selection }: { selection: CreditSelection }) {
  const { recommend, recommendationsCurrent, search } = selection;
  return (<>
        {recommend.error && <div className='sc-stack'>
          <Plate view='negative' title='Не удалось подобрать продукты'>Сумма, срок и цель сохранены. Повторите запрос подбора.</Plate>
          <Button view='secondary' size={40} loading={recommend.isPending} onClick={search}>Повторить подбор</Button>
        </div>}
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
