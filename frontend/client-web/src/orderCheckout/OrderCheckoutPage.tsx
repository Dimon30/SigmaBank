import { Button } from '@alfalab/core-components-button';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, Card, ErrorPlate, Loading, LoginScreen, Page, unwrap, useAuth } from '@smartcredit/shared';
import { Link, Navigate, useNavigate, useParams, useSearchParams } from 'react-router';
import { RegisterPage } from '../pages/RegisterPage';
import { FinancingForm } from './FinancingForm';
import { orderPath, useCheckoutPreview, type Financing, type Order } from './api';
import { OrderInvoice, OrderSummary } from './OrderSummary';

function ClientFinancing({ token, order }: { token: string; order: Order }) {
  const { api } = useAuth();
  const navigate = useNavigate();
  const cache = useQueryClient();
  const accept = useMutation({
    mutationFn: (terms: Financing) => unwrap(api.POST('/api/v1/client/referrals/accept', { body: { token, ...terms } })),
    onSuccess: ({ applicationId }) => {
      void cache.invalidateQueries({ queryKey: ['applications'] });
      void cache.invalidateQueries({ queryKey: ['checkout-preview', token] });
      navigate('/applications/' + applicationId, { replace: true });
    },
    onError: () => { void cache.invalidateQueries({ queryKey: ['checkout-preview', token] }); },
  });
  return <FinancingForm order={order}>{(terms, ready) => <div className='sc-stack'>
    <div><Button view='accent' disabled={!ready} loading={accept.isPending} onClick={() => accept.mutate(terms)}>Создать заявку по заказу</Button></div>
    {accept.error instanceof ApiError && accept.error.status === 404 && order.source === 'SHOP'
      ? <p className='sc-error-message' role='alert'>Заказ недоступен для оформления. Вернитесь в каталог, чтобы посмотреть актуальную цену.</p>
      : accept.error && <ErrorPlate error={accept.error} title='Не удалось создать заявку' />}
  </div>}</FinancingForm>;
}

function Checkout({ token, order, agentName, applicationId }: { token: string; order: Order; agentName: string; applicationId: string | null }) {
  const { user, logout } = useAuth();
  const [query, setQuery] = useSearchParams();
  const mode = query.get('mode') ?? (user?.role === 'CLIENT' ? 'credit' : null);
  const authStep = (step: string) => {
    if (user && user.role !== 'CLIENT') logout();
    setQuery({ mode: 'credit', step });
  };

  return <Page title='Оформление заказа' actions={<Link to='/shop'>К каталогу</Link>}>
    <div className='sc-grid sc-grid--2 order-checkout-grid'>
      <OrderSummary order={order} agentName={agentName} showDeadline={!applicationId && order.paymentStatus !== 'PAID'} />
      {order.paymentStatus === 'PAID'
        ? <OrderInvoice order={order} />
        : <Card title='Способ оплаты'><div className='sc-stack'>
          <div className='sc-row'>
            <Button size={40} aria-pressed={mode === 'invoice'} view={mode === 'invoice' ? 'accent' : 'secondary'} onClick={() => setQuery({ mode: 'invoice' })}>Оплатить по счёту</Button>
            <Button size={40} aria-pressed={mode === 'credit'} view={mode === 'credit' ? 'accent' : 'secondary'} onClick={() => setQuery({ mode: 'credit' })}>Рассчитать кредит</Button>
          </div>
          {mode === 'credit' && applicationId && <div className='sc-stack'>
            <p>По заказу уже создана заявка.</p><Link to={'/applications/' + applicationId}>Открыть мою заявку</Link>
          </div>}
          {mode === 'credit' && !applicationId && (user?.role === 'CLIENT'
            ? <ClientFinancing token={token} order={order} />
            : <FinancingForm order={order}>{(_, ready) => <div className='sc-row'>
              <Button view='accent' disabled={!ready} onClick={() => authStep('login')}>Войти в SigmaBank</Button>
              <Button view='secondary' disabled={!ready} onClick={() => authStep('register')}>Зарегистрироваться в SigmaBank</Button>
            </div>}</FinancingForm>)}
        </div></Card>}
    </div>
    {order.paymentStatus === 'PAID' && applicationId && <p><Link to={'/applications/' + applicationId}>Открыть мою заявку</Link></p>}
    {mode === 'invoice' && order.paymentStatus !== 'PAID' && <div className='sc-section'><OrderInvoice order={order} /></div>}
  </Page>;
}

function OrderLanding({ token }: { token: string }) {
  const preview = useCheckoutPreview(token);
  if (preview.isPending) return <Page title='Заказ'><Loading /></Page>;
  if (!preview.data || preview.error) {
    const unavailable = preview.error instanceof ApiError && [403, 404, 410].includes(preview.error.status);
    return <Page title={unavailable ? 'Заказ недоступен' : 'Заказ'}><Card><div className='sc-stack'>
      {unavailable ? <p className='sc-error-message'>Срок предложения мог истечь. Запросите актуальный заказ у продавца. Если вы уже начали заявку, откройте свой кабинет.</p>
        : <><ErrorPlate error={preview.error} title='Не удалось загрузить заказ' />
          <Button view='secondary' onClick={() => void preview.refetch()}>Загрузить ещё раз</Button></>}
      <div className='sc-row'><Link to='/applications'>Мои заявки</Link><Link to='/shop'>К каталогу</Link></div>
    </div></Card></Page>;
  }
  return <Checkout token={token} {...preview.data} />;
}

export function OrderCheckoutPage() {
  const { token = '' } = useParams();
  const { user } = useAuth();
  const [query] = useSearchParams();
  const path = orderPath(token) + '?mode=credit';
  const loginPath = path + '&step=login';
  const registerPath = path + '&step=register';
  if (!user && query.get('step') === 'login') return <LoginScreen product='Кредит на покупку' title='Вход в SigmaBank'
    subtitle='После входа вы вернётесь к расчёту своего заказа.' roles={['CLIENT']} demoTitle='Кабинет компании'
    register={<p>Нет учётной записи? <Link to={registerPath}>Зарегистрироваться в SigmaBank</Link></p>} />;
  if (!user && query.get('step') === 'register') return <RegisterPage successPath={path} loginPath={loginPath} />;
  if (query.has('step')) return <Navigate replace to={path} />;
  return <OrderLanding key={token} token={token} />;
}
