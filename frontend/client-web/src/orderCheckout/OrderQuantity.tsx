const quantities = [1, 2, 3, 4, 5];
const optionalQuantities = [0, ...quantities];

type Props = {
  itemName: string;
  required: boolean;
  value: number;
  disabled: boolean;
  onChange: (quantity: number) => void;
};

export function OrderQuantity({ itemName, required, value, disabled, onChange }: Props) {
  const options = required ? quantities : optionalQuantities;
  return <select aria-label={'Количество: ' + itemName} className='order-choice' value={value}
    disabled={disabled} onChange={(event) => onChange(Number(event.target.value))}>
    {options.map(quantity => <option key={quantity} value={quantity}>{quantity === 0 ? 'Не включать' : quantity + ' шт.'}</option>)}
  </select>;
}
