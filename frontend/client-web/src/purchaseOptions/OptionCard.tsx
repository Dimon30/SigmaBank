import { Button } from '@alfalab/core-components-button';
import { formatMoney } from '@smartcredit/shared';
import type { PurchaseOption } from './api';

export function OptionCard({ option, canSelect, selected, selfFunded, choose }: {
  option: PurchaseOption; canSelect: boolean; selected: boolean; selfFunded: boolean; choose: () => void;
}) {
  return <article className='purchase-option' aria-label={option.title}>
    <h4>{option.title}</h4>
    <p>{option.reason}</p>
    <ul>{option.items.map(item => <li key={item.sku}>{item.name} · {item.quantity} шт.</li>)}</ul>
    {!!option.deferredItems?.length && <div><strong>Отложено</strong>
      <ul>{option.deferredItems.map(item => <li key={item.sku}>{item.name} · {item.quantity} шт.</li>)}</ul>
    </div>}
    <dl>
      <dt>Цена комплектации</dt><dd>{formatMoney(option.totalRub, 2)}</dd>
      {!selfFunded && <><dt>Собственные средства</dt><dd>{formatMoney(option.ownFundsRub, 2)}</dd></>}
    </dl>
    {selfFunded ? <p>{option.extraOwnRub > 0 ? `Не хватает ${formatMoney(option.extraOwnRub, 2)}.` : 'Ваших средств достаточно.'}</p>
      : option.extraOwnRub > 0 && <p>Сверх запланированного взноса {formatMoney(option.extraOwnRub, 2)}</p>}
    {selected ? <strong>Выбранная комплектация</strong> : canSelect &&
      <Button size={40} view='secondary' onClick={choose}>Выбрать</Button>}
  </article>;
}
