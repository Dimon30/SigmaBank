import { Link, NavLink } from 'react-router';
import { useQueryClient } from '@tanstack/react-query';
import { useAuth } from '@smartcredit/shared';
import { ThemeButton } from './Theme';

export function CabinetHeader({ live }: { live: boolean }) {
  const { user, logout } = useAuth();
  const queryClient = useQueryClient();
  return <header className='sigma-header'>
    <Link to='/' className='sigma-brand' aria-label='SigmaBank — главная'><b>Σ</b><span>Sigma<span>Bank</span><small>ДЛЯ БИЗНЕСА</small></span></Link>
    <nav className='sigma-nav' aria-label='Основная навигация'>
      {[['/credit', 'Подобрать кредит'], ['/applications', 'Мои заявки'], ['/company', 'Компания']].map(([to, title]) => <NavLink key={to} to={to} className={({ isActive }) => 'sigma-nav-link' + (isActive ? ' active' : '')}>{title}</NavLink>)}
    </nav>
    <div className='sigma-actions'><span className={'sc-live '+(live ? 'sc-live--on' : '')} title={live ? 'Обновления подключены' : 'Подключение обновлений'} aria-label={live ? 'Обновления подключены' : 'Подключение обновлений'} />
      <ThemeButton /><Link to='/' className='sigma-profile' aria-label={'Главная кабинета: ' + (user?.companyName ?? user?.fullName ?? '')}><span className='sigma-avatar'>{user?.fullName.split(' ').slice(0, 2).map(s => s[0]).join('')}</span><span>{user?.fullName}<small>{user?.companyName}</small></span></Link>
      <button type='button' className='sigma-logout' onClick={() => { logout(); queryClient.clear(); }}>Выйти</button>
    </div>
  </header>;
}
