import { Select } from '@alfalab/core-components-select';

const quantities = [1, 2, 3, 4, 5].map((value) => ({
  key: String(value), content: value + ' шт.', value,
}));
const optionalQuantities = [{ key: '0', content: 'Не включать', value: 0 }, ...quantities];

type Props = {
  source: 'AGENT' | 'SHOP';
  itemName: string;
  required: boolean;
  value: number;
  disabled: boolean;
  onChange: (quantity: number) => void;
};

export function OrderQuantity({ source, itemName, required, value, disabled, onChange }: Props) {
  const options = required ? quantities : optionalQuantities;
  if (source === 'SHOP') {
    return <select aria-label={'Количество: ' + itemName} className='order-choice' value={value}
      disabled={disabled} onChange={(event) => onChange(Number(event.target.value))}>
      {options.map((option) => <option key={option.key} value={option.value}>{option.content}</option>)}
    </select>;
  }
  return <div className='order-agent-quantity' role='group' aria-label={itemName}>
    <Select block size={48} options={options} selected={String(value)} disabled={disabled}
      label={<>Количество<span className='order-quantity-context'>: {itemName}</span></>}
      onChange={({ selected }) => {
        const option = options.find(({ key }) => key === selected?.key);
        if (option) onChange(option.value);
      }}
    />
  </div>;
}
