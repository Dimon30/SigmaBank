import { Button } from '@alfalab/core-components-button';
import { useQuery } from '@tanstack/react-query';
import { ApiError, Card, ErrorPlate, Loading, Page, unwrap, useAuth } from '@smartcredit/shared';
import { orderPath } from '../orderCheckout/api';
import { Navigate, useNavigate } from 'react-router';
import './landing.css';

export function GuestInvitation({ token }: { token: string }) {
  const { api, user, logout } = useAuth();
  const navigate = useNavigate();
  const enterAsClient = (step: 'login' | 'register') => {
    if (user) logout();
    navigate('?step=' + step);
  };
  const preview = useQuery({
    queryKey: ['public-referral', token],
    queryFn: ({ signal }) => unwrap(api.POST('/api/v1/public/referrals/preview', { body: { token }, signal })),
    retry: false,
    gcTime: 0,
  });

  if (preview.isPending) return <Page title='Приглашение на кредит'><Loading /></Page>;
  if (preview.error instanceof ApiError && preview.error.status === 404) {
    return <Page title='Приглашение недоступно'><Card>
      <p>Проверьте ссылку или попросите отправителя создать новое приглашение. Если вы уже начали заявку, войдите в свой кабинет.</p>
      <Button view='secondary' onClick={() => enterAsClient('login')}>Войти</Button>
    </Card></Page>;
  }
  if (preview.error || !preview.data) return <Page title='Приглашение на кредит'><Card>
    <ErrorPlate error={preview.error} title='Не удалось загрузить приглашение' />
    <Button view='secondary' onClick={() => void preview.refetch()}>Попробовать ещё раз</Button>
  </Card></Page>;

  if (preview.data.order) return <Navigate to={orderPath(token)} replace />;
  return <main className='sc-login sc-referral-landing'>
    <div className='sc-login__brand'><span className='sc-brand__mark' aria-hidden>Σ</span>
      <span className='sc-brand__name'>SigmaBank</span><span className='sc-brand__product'>Кредит для бизнеса</span>
    </div>
    <section className='sc-card sc-stack'>
      <h1>Вас приглашает {preview.data.agentName}</h1>
      <p>По этой ссылке вы можете оформить кредит для вашей компании. Войдите или зарегистрируйтесь, чтобы принять приглашение.</p>
      <p className='sc-muted'>После подтверждения агент увидит этап заявки. Документы и условия кредита останутся в вашем кабинете и у банка.</p>
      {user && <p>Сейчас открыт кабинет агента. Для входа или регистрации клиента в этой вкладке сеанс агента завершится. Чтобы сохранить его, откройте ссылку в окне инкогнито.</p>}
      <div className='sc-row'>
        <Button view='accent' onClick={() => enterAsClient('login')}>Войти</Button>
        <Button view='secondary' onClick={() => enterAsClient('register')}>Зарегистрироваться в SigmaBank</Button>
      </div>
    </section>
  </main>;
}
