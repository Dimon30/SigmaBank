import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { ApiError, useAuth, unwrap } from '@smartcredit/shared';

const TRACKING_KEY = 'sc-registration-tracking';
type Tracking = { id: string; accessToken: string };
type Status = { status: 'PENDING' | 'APPROVED' | 'REJECTED'; statusTitle: string; submittedAt: string; reviewedAt: string | null; message: string | null };

function readTracking(): Tracking | null {
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(TRACKING_KEY) ?? 'null');
    if (typeof value !== 'object' || value === null) return null;
    const row = value as Record<string, unknown>;
    return typeof row['id'] === 'string' && typeof row['accessToken'] === 'string'
      ? { id: row['id'], accessToken: row['accessToken'] }
      : null;
  } catch { return null; }
}

export function RegistrationPendingPage() {
  const { api } = useAuth();
  const [searchParams] = useSearchParams();
  const returnTo = safeReturnPath(searchParams.get('returnTo')) ?? '/login';
  const [tracking] = useState(readTracking);
  const [status, setStatus] = useState<Status | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!tracking) return;
    let active = true;
    const refresh = async () => {
      try {
        const next = await unwrap(api.POST('/api/v1/auth/registration-requests/{id}/status', {
          params: { path: { id: tracking.id } }, body: { accessToken: tracking.accessToken },
        }));
        if (active) { setStatus(next); setError(null); }
      } catch (cause) {
        if (active) setError(cause instanceof ApiError ? cause.message : 'Не удалось обновить статус заявки');
      }
    };
    void refresh();
    const timer = window.setInterval(() => void refresh(), 7000);
    return () => { active = false; window.clearInterval(timer); };
  }, [api, tracking]);

  if (!tracking) {
    return <div className='sc-login sc-register'><Plate view='attention' title='Заявка не найдена в этой вкладке'>Откройте страницу в той вкладке, где отправляли регистрацию, или подайте заявку заново.</Plate><Link to='/register'>Вернуться к регистрации</Link></div>;
  }

  return (
    <div className='sc-login sc-register'>
      <div className='sc-login__brand'><span className='sc-brand__mark' aria-hidden>Σ</span><span className='sc-brand__name'>SigmaBank</span><span className='sc-brand__product'>Кредитный кабинет</span></div>
      <div className='sc-card sc-register__form sc-stack'>
        <Typography.Title tag='h1' view='small' font='system' weight='bold'>
          {status?.statusTitle ?? 'Заявка отправлена'}
        </Typography.Title>
        {status?.status === 'PENDING' && <Plate view='attention' title='Проверяем данные'>Сотрудники банка проверяют заявку и фотографии паспорта. Статус на этой странице обновляется автоматически. Фото будут удалены после решения.</Plate>}
        {status?.status === 'APPROVED' && <Plate view='positive' title='Теперь можно войти'>Заявка одобрена. Войдите в кабинет, используя логин и пароль, указанные при регистрации.</Plate>}
        {status?.status === 'REJECTED' && <Plate view='negative' title='Нужно исправить данные'>{status.message || 'Сотрудники банка не смогли подтвердить заявку.'}</Plate>}
        {!status && <Plate view='attention' title='Получаем статус заявки'>Номер заявки сохранён только в этой вкладке. Обновляем информацию автоматически.</Plate>}
        {error && <Typography.Text view='secondary-small' color='secondary'>{error}. Повторяем запрос…</Typography.Text>}
        {status?.status === 'APPROVED' && <Link to={returnTo}><Button view='accent'>Перейти ко входу</Button></Link>}
        {status?.status === 'REJECTED' && <Link to='/register'>Подать заявку повторно</Link>}
      </div>
    </div>
  );
}

function safeReturnPath(value: string | null): string | null {
  if (!value || !value.startsWith('/') || value.startsWith('//') || value.includes('\\')) return null;
  try {
    const url = new URL(value, window.location.origin);
    return url.origin === window.location.origin ? `${url.pathname}${url.search}${url.hash}` : null;
  } catch {
    return null;
  }
}
