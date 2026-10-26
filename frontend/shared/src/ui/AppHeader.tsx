import { useQueryClient } from '@tanstack/react-query';
import { Link, NavLink } from 'react-router';
import { useAuth } from '../auth/AuthProvider';
import { ThemeButton } from './Theme';

export interface NavItem {
  to: string;
  title: string;
}

export function AppHeader({ product, nav, live }: { product: string; nav: NavItem[]; live?: boolean }) {
  const { user, logout } = useAuth();
  const queryClient = useQueryClient();
  return (
    <header className='sigma-header sigma-bank-header'>
      <Link to='/' className='sigma-brand' aria-label='SigmaBank — очередь заявок'>
        <b aria-hidden>Σ</b><span>Sigma<span>Bank</span><small>{product}</small></span>
      </Link>
      <nav className='sigma-nav' aria-label='Разделы'>
        {nav.map((item) => (
          <NavLink
            key={item.to}
            to={item.to}
            end={item.to === '/'}
            className={({ isActive }) => `sigma-nav-link${isActive ? ' active' : ''}`}
          >
            {item.title}
          </NavLink>
        ))}
      </nav>
      <div className='sigma-actions'>
        {user && live !== undefined && (
          <span className={`sc-live ${live ? 'sc-live--on' : ''}`} title='Изменения приходят без перезагрузки страницы'>
            {live ? 'Онлайн' : 'Подключаемся…'}
          </span>
        )}
        <ThemeButton />
        {user && (
          <>
            <Link to='/' className='sigma-profile' aria-label={`Очередь заявок: ${user.fullName}`}>
              <span className='sigma-avatar'>{user.fullName.split(' ').slice(0, 2).map((s) => s[0]).join('')}</span>
              <span>{user.fullName}<small>{user.position}</small></span>
            </Link>
            <button type='button' className='sigma-logout' onClick={() => { logout(); queryClient.clear(); }}>Выйти</button>
          </>
        )}
      </div>
    </header>
  );
}
