import { Button } from '@alfalab/core-components-button';
import { NavLink } from 'react-router';
import { useAuth } from '../auth/AuthProvider';

export interface NavItem {
  to: string;
  title: string;
}

/** Шапка: бренд, навигация, пользователь. Прототип — не сайт реального банка. */
export function AppHeader({ product, nav, live }: { product: string; nav: NavItem[]; live?: boolean }) {
  const { user, logout } = useAuth();
  return (
    <header className='sc-header'>
      <div className='sc-header__inner'>
        <div className='sc-brand'>
          <span className='sc-brand__mark' aria-hidden>
            Σ
          </span>
          <span className='sc-brand__name'>SigmaBank</span>
          <span className='sc-brand__product'>{product}</span>
        </div>
        <nav className='sc-nav' aria-label='Разделы'>
          {nav.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.to === '/'}
              className={({ isActive }) => (isActive ? 'sc-nav__link sc-nav__link--active' : 'sc-nav__link')}
            >
              {item.title}
            </NavLink>
          ))}
        </nav>
        {user && live !== undefined && (
          <span className={`sc-live ${live ? 'sc-live--on' : ''}`} title='Изменения приходят без перезагрузки страницы'>
            {live ? 'Онлайн' : 'Подключаемся…'}
          </span>
        )}
        {user && (
          <div className='sc-user'>
            <div className='sc-user__text'>
              <span className='sc-user__name'>{user.fullName}</span>
              <span className='sc-user__sub'>{user.companyName ?? user.position}</span>
            </div>
            <Button view='secondary' size={32} onClick={logout}>
              Выйти
            </Button>
          </div>
        )}
      </div>
    </header>
  );
}
