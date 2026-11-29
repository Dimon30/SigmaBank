import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { PasswordInput } from '@alfalab/core-components-password-input';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { useQuery } from '@tanstack/react-query';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Navigate } from 'react-router';
import { API_AVAILABLE } from '../api/http';
import { unwrap } from '../api/client';
import { SystemStatus } from '../SystemStatus';
import type { DemoAccount, Role } from '../api/types';
import { useFormDraft } from '../forms/useFormDraft';
import { useAuth } from '../auth/AuthProvider';

/** Экран входа: логин и пароль + демо-панель (персоны в один клик — только в демо-режиме). */
export function LoginScreen({
  product,
  title,
  subtitle,
  roles,
  demoTitle,
  register,
}: {
  product: string;
  title: string;
  subtitle: string;
  roles: Role[];
  demoTitle: string;
  /** Ссылка на регистрацию — только в кабинете клиента. */
  register?: ReactNode;
}) {
  const { api, user, login, demoLogin } = useAuth();
  const { values: { login: loginName }, setField, clear } = useFormDraft('login', { login: '' });
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);

  const demo = useQuery({
    queryKey: ['demo-accounts'],
    enabled: API_AVAILABLE,
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/auth/demo-accounts', {
      signal: AbortSignal.any([signal, AbortSignal.timeout(15_000)]),
    })),
    retry: false,
  });

  if (user) return <Navigate to='/' replace />;

  const run = async (key: string, action: () => Promise<void>) => {
    setBusy(key);
    setError(null);
    try {
      await action();
      clear();
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Не удалось войти');
    } finally {
      setBusy(null);
    }
  };

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!API_AVAILABLE) return;
    void run('form', () => login(loginName.trim(), password));
  };

  const accounts: DemoAccount[] = (demo.data ?? []).filter((a) => roles.includes(a.role));

  return (
    <div className='sc-login'>
      <div className='sc-login__brand'>
        <span className='sc-brand__mark' aria-hidden>
          Σ
        </span>
        <span className='sc-brand__name'>SigmaBank</span>
        <span className='sc-brand__product'>{product}</span>
      </div>
      <div className='sc-login__grid'>
        <form className='sc-card sc-login__form' onSubmit={submit}>
          <Typography.Title tag='h1' view='small' font='system' weight='bold'>
            {title}
          </Typography.Title>
          <Typography.Text view='primary-medium' color='secondary' tag='p'>
            {subtitle}
          </Typography.Text>
          <Input
            label='Логин'
            block
            value={loginName}
            autoComplete='username'
            onChange={(_, { value }) => setField('login', value)}
          />
          <PasswordInput
            label='Пароль'
            block
            value={password}
            autoComplete='current-password'
            onChange={(_, { value }) => setPassword(value)}
          />
          {error && (
            <Plate view='negative' title='Не удалось войти'>
              {error}
            </Plate>
          )}
          <Button type='submit' view='accent' block loading={busy === 'form'} disabled={!API_AVAILABLE || !loginName || !password}>
            Войти
          </Button>
          {register}
        </form>

        {accounts.length > 0 && (
          <section className='sc-card sc-demo'>
            <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
              {demoTitle}
            </Typography.Title>
            <Typography.Text view='primary-small' color='secondary' tag='p'>
              Вход в один клик для проверки сценариев. Пароль для всех — demo1234.
            </Typography.Text>
            <ul className='sc-demo__list'>
              {accounts.map((a) => (
                <li key={a.login}>
                  <button
                    type='button'
                    className='sc-demo__item'
                    disabled={busy !== null}
                    onClick={() => void run(a.login, () => demoLogin(a.login))}
                  >
                    <span className='sc-demo__title'>{a.companyName ?? a.fullName}</span>
                    <span className='sc-demo__sub'>{a.companyName ? `${a.fullName} · ${a.position}` : a.position}</span>
                    {a.scenario && <span className='sc-demo__scenario'>{a.scenario}</span>}
                    {busy === a.login && <span className='sc-demo__busy'>Входим…</span>}
                  </button>
                </li>
              ))}
            </ul>
          </section>
        )}
        {demo.data === undefined && (
          <SystemStatus status={demo.isPaused ? 'paused' : demo.status} onRetry={() => void demo.refetch()} />
        )}
      </div>
    </div>
  );
}
