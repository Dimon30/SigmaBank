import { ThemeButton } from '@smartcredit/shared';
import { Link } from 'react-router';
import './storefront.css';

export function StoreHeader({ name = 'Магазин оборудования' }: { name: string | undefined }) {
  return <header className='store-header'>
    <div className='store-wrap store-header__inner'>
      <Link to='/shop' className='store-brand'>
        <span className='store-brand__mark' aria-hidden='true'><i /><i /><i /></span>{name}
      </Link>
      <ThemeButton />
    </div>
  </header>;
}
