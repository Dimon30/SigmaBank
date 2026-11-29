import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, Card, ErrorPlate, formatDateTime, Loading, LoginScreen, Page, unwrap, useAuth } from '@smartcredit/shared';
import { Link, Navigate, useNavigate, useParams, useSearchParams } from 'react-router';
import { orderPath } from '../orderCheckout/api';
import { RegisterPage } from '../pages/RegisterPage';
import { GuestInvitation } from './GuestInvitation';
import { useInvitation } from './api';

function ClientInvitation({ token }: { token: string }) {
  const { api, user, logout } = useAuth();
  const cache = useQueryClient();
  const navigate = useNavigate();
  const preview = useInvitation(token);
  const accept = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/client/referrals/accept', { body: { token, ownFundsRub: null, termMonths: null } })),
    onSuccess: ({ applicationId }) => {
      void cache.invalidateQueries({ queryKey: ['applications'] });
      navigate('/applications/' + applicationId, { replace: true });
    },
    onError: () => { void preview.refetch(); },
  });

  if (preview.isPending) return <Page title='Приглашение на кредит'><Loading /></Page>;
  const unavailable = preview.error instanceof ApiError && [400, 403, 404, 409, 410].includes(preview.error.status);
  if (unavailable) return <Page title='Приглашение недоступно'>
    <Card><p className='sc-error-message'>Возможно, срок ссылки истёк или её уже использовали. Вы можете оформить кредит самостоятельно.</p>
      <div className='sc-row'><Link to='/credit'>Подобрать кредит самостоятельно</Link>
        <Button view='text' onClick={logout}>Сменить учётную запись</Button></div>
    </Card>
  </Page>;
  if (preview.error || !preview.data) return <Page title='Приглашение на кредит'><Card>
    <ErrorPlate error={preview.error} title='Не удалось проверить приглашение' />
    <Button view='secondary' onClick={() => void preview.refetch()}>Проверить ещё раз</Button>
  </Card></Page>;
  const invitation = preview.data;
  if (invitation.order) return <Navigate replace to={orderPath(token)} />;
  return <Page title='Приглашение на кредит' subtitle={user?.companyName ?? user?.fullName}>
    <Card title={'Вас приглашает ' + invitation.agentName}>
      <div className='sc-stack'>
        {invitation.applicationId
          ? <><p>Вы уже начали заявку по этой ссылке.</p><Link to={'/applications/' + invitation.applicationId}>Открыть мою заявку</Link></>
          : <>
            <p>Если вы начнёте заявку по приглашению, {invitation.program === 'EXTERNAL' ? 'партнёр' : 'сотрудник банка'} увидит этап её рассмотрения и получит вознаграждение при подписании договора. Вы сами заполняете заявку, отправляете её и подписываете договор.</p>
            <p>Если у вас уже есть самостоятельный черновик, продолжайте его в разделе «Мои заявки». Это приглашение создаст отдельную заявку.</p>
            <Link to='/applications'>Мои заявки</Link>
            <div>Приглашение действует до {formatDateTime(invitation.expiresAt)}.</div>
            <div className='sc-row'>
              <Button view='accent' loading={accept.isPending} onClick={() => accept.mutate()}>Начать заявку по приглашению</Button>
              <Link to='/credit'>Оформить самостоятельно</Link>
            </div>
          </>}
        {accept.error && !invitation.applicationId && <ErrorPlate error={accept.error} title='Не удалось открыть заявку по приглашению' />}
      </div>
    </Card>
  </Page>;
}

export function InvitationPage() {
  const { token = '' } = useParams();
  const { user } = useAuth();
  const [query] = useSearchParams();
  const path = '/referral/' + encodeURIComponent(token);
  const loginPath = path + '?step=login';
  const registerPath = path + '?step=register';
  if (!user) {
    if (query.get('step') === 'login') return <LoginScreen product='Кредит для бизнеса' title='Вход по приглашению'
      subtitle='Войдите в кабинет компании, чтобы продолжить по приглашению.'
      roles={['CLIENT']} demoTitle='Вход в демо-кабинет клиента'
      register={<p>Нет учётной записи? <Link to={registerPath}>Зарегистрироваться в SigmaBank</Link></p>} />;
    if (query.get('step') === 'register') return <RegisterPage successPath={path} loginPath={loginPath} />;
    return <GuestInvitation token={token} />;
  }
  if (user.role !== 'CLIENT') return <GuestInvitation token={token} />;
  if (query.has('step')) return <Navigate to={path} replace />;
  return <ClientInvitation key={token} token={token} />;
}
