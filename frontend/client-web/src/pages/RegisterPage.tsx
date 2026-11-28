import { Button } from '@alfalab/core-components-button';
import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { PasswordInput } from '@alfalab/core-components-password-input';
import { Plate } from '@alfalab/core-components-plate';
import { Select } from '@alfalab/core-components-select';
import { Typography } from '@alfalab/core-components-typography';
import { useRef, useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import {
  ApiError,
  API_AVAILABLE,
  Fact,
  formatDate,
  fieldProblems,
  unwrap,
  useAuth,
  type FieldProblem,
  type RegistrationCompany,
  type RegistrationRequest,
  type TokenResponse,
} from '@smartcredit/shared';

const EMPTY: RegistrationRequest = {
  inn: '',
  lastName: '',
  firstName: '',
  middleName: '',
  position: '',
  phone: '',
  email: '',
  login: '',
  password: '',
  personalDataConsent: false,
  authorityConfirmed: false,
};

/** Подключение компании к кабинету: компания по ИНН из ЕГРЮЛ/ЕГРИП, представитель, вход, согласия. */
export function RegisterPage({ successPath = '/', loginPath = '/login' }: { successPath?: string; loginPath?: string }) {
  const { api, user, startSession } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState<RegistrationRequest>(EMPTY);
  const [repeat, setRepeat] = useState('');
  const [company, setCompany] = useState<RegistrationCompany | null>(null);
  const [problems, setProblems] = useState<FieldProblem[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<'lookup' | 'submit' | null>(null);
  const lookupGeneration = useRef(0);
  const submitting = useRef(false);

  if (user) return <Navigate to={successPath} replace />;

  const problem = (field: string) => problems.find((p) => p.field === field)?.message;
  const set = (patch: Partial<RegistrationRequest>) => {
    setForm((f) => ({ ...f, ...patch }));
    const touched = Object.keys(patch);
    setProblems((ps) => ps.filter((p) => !touched.includes(p.field)));
  };

  const lookup = async () => {
    if (!API_AVAILABLE) return;
    const inn = form.inn;
    if (inn.length !== 10 && inn.length !== 12) {
      setProblems((ps) => [...ps.filter((p) => p.field !== 'inn'), { field: 'inn', message: 'Введите ИНН из 10 или 12 цифр' }]);
      return;
    }
    const generation = ++lookupGeneration.current;
    setBusy('lookup');
    setError(null);
    setCompany(null);
    try {
      const found = await unwrap(api.GET('/api/v1/auth/registration/company', { params: { query: { inn } } }));
      if (generation !== lookupGeneration.current) return;
      setCompany(found);
      set({ position: found.positions[0] ?? '' });
      prefillHead(found, found.positions[0] ?? '');
    } catch (e) {
      if (generation !== lookupGeneration.current) return;
      const message = e instanceof ApiError ? e.message : 'Не удалось проверить ИНН';
      setProblems((ps) => [...ps.filter((p) => p.field !== 'inn'), { field: 'inn', message }]);
    } finally {
      if (generation === lookupGeneration.current) setBusy(null);
    }
  };

  /** Руководитель или сам ИП — ФИО берём из реестра, если поля ещё пустые. */
  const prefillHead = (c: RegistrationCompany, position: string) => {
    if (position !== c.positions[0] || !c.headName) return;
    const [lastName = '', firstName = '', ...rest] = c.headName.trim().split(/\s+/).filter(Boolean)
      .map((w) => w.charAt(0).toUpperCase() + w.slice(1).toLowerCase());
    setForm((f) => (f.lastName || f.firstName ? f : { ...f, lastName, firstName, middleName: rest.join(' ') }));
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!API_AVAILABLE || submitting.current) return;
    if (form.password !== repeat) {
      setProblems((ps) => [...ps, { field: 'repeat', message: 'Пароли не совпадают' }]);
      return;
    }
    submitting.current = true;
    setBusy('submit');
    setError(null);
    try {
      const response: TokenResponse = await unwrap(api.POST('/api/v1/auth/register', { body: form }));
      startSession(response);
      navigate(successPath, { replace: true });
    } catch (err) {
      const details = err instanceof ApiError ? fieldProblems(err.details) : [];
      if (err instanceof ApiError && details.length > 0) {
        setProblems(details);
        setError(err.code === 'VALIDATION_ERROR' ? 'Проверьте поля, отмеченные красным' : err.message);
      } else {
        setError(err instanceof ApiError ? err.message : 'Не удалось зарегистрироваться');
      }
    } finally {
      submitting.current = false;
      setBusy(null);
    }
  };

  const canSubmit = company?.active && !company.alreadyRegistered && company.positions.length > 0;

  return (
    <div className='sc-login sc-register'>
      <div className='sc-login__brand'>
        <span className='sc-brand__mark' aria-hidden>
          Σ
        </span>
        <span className='sc-brand__name'>SigmaBank</span>
        <span className='sc-brand__product'>Кредитный кабинет</span>
      </div>
      <form className='sc-card sc-register__form' onSubmit={submit} noValidate>
        {!API_AVAILABLE && <Plate view='attention' title='Сервер кабинета не подключён'>Регистрация временно недоступна.</Plate>}
        <Typography.Title tag='h1' view='small' font='system' weight='bold'>
          Регистрация в SigmaBank
        </Typography.Title>
        <Typography.Text view='primary-medium' color='secondary' tag='p'>
          Сведения о компании подтянем из ЕГРЮЛ/ЕГРИП по ИНН — вводить их не нужно.
        </Typography.Text>

        <section className='sc-register__section'>
          <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
            1. Компания
          </Typography.Title>
          <div className='sc-register__inn'>
            <Input
              label='ИНН организации или ИП'
              block
              disabled={busy === 'submit'}
              inputMode='numeric'
              maxLength={12}
              value={form.inn}
              error={problem('inn')}
              onChange={(_, { value }) => {
                lookupGeneration.current += 1;
                setBusy((current) => current === 'lookup' ? null : current);
                set({ inn: value.replace(/\D/g, '') });
                setCompany(null);
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  if (!API_AVAILABLE) return;
                  void lookup();
                }
              }}
            />
            <Button view='secondary' size={56} loading={busy === 'lookup'} disabled={!API_AVAILABLE || busy === 'submit' || (form.inn.length !== 10 && form.inn.length !== 12)} onClick={() => void lookup()}>
              Найти
            </Button>
          </div>
          <RegistrationCompanyPreview company={company} loginPath={loginPath} />
        </section>

        {canSubmit && (
          <>
            <section className='sc-register__section'>
              <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
                2. Представитель компании
              </Typography.Title>
              <div className='sc-grid sc-grid--3'>
                <Input label='Фамилия' block disabled={busy === 'submit'} value={form.lastName} error={problem('lastName')} autoComplete='family-name' onChange={(_, { value }) => set({ lastName: value })} />
                <Input label='Имя' block disabled={busy === 'submit'} value={form.firstName} error={problem('firstName')} autoComplete='given-name' onChange={(_, { value }) => set({ firstName: value })} />
                <Input
                  label='Отчество'
                  hint='Если есть'
                  block
                  disabled={busy === 'submit'}
                  value={form.middleName ?? ''}
                  error={problem('middleName')}
                  autoComplete='additional-name'
                  onChange={(_, { value }) => set({ middleName: value })}
                />
              </div>
              <div className='sc-grid sc-grid--3'>
                <Select
                  label='Должность'
                  block
                  disabled={busy === 'submit'}
                  options={company.positions.map((p) => ({ key: p, content: p }))}
                  selected={form.position || null}
                  {...(problem('position') ? { error: problem('position') } : {})}
                  onChange={({ selected }) => {
                    if (!selected) return;
                    set({ position: selected.key });
                    prefillHead(company, selected.key);
                  }}
                />
                <Input
                  label='Мобильный телефон'
                  hint='+7 9XX XXX-XX-XX'
                  block
                  disabled={busy === 'submit'}
                  inputMode='tel'
                  value={form.phone}
                  error={problem('phone')}
                  autoComplete='tel'
                  onChange={(_, { value }) => set({ phone: value })}
                />
                <Input label='Email' block disabled={busy === 'submit'} inputMode='email' value={form.email} error={problem('email')} autoComplete='email' onChange={(_, { value }) => set({ email: value })} />
              </div>
            </section>

            <section className='sc-register__section'>
              <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
                3. Вход в кабинет
              </Typography.Title>
              <div className='sc-grid sc-grid--3'>
                <Input
                  label='Логин'
                  hint='Латинские буквы, цифры, точка, дефис'
                  block
                  disabled={busy === 'submit'}
                  value={form.login}
                  error={problem('login')}
                  autoComplete='username'
                  onChange={(_, { value }) => set({ login: value.trim() })}
                />
                <PasswordInput
                  label='Пароль'
                  hint='Не короче 8 символов, буквы и цифры'
                  block
                  disabled={busy === 'submit'}
                  value={form.password}
                  error={problem('password')}
                  autoComplete='new-password'
                  onChange={(_, { value }) => set({ password: value })}
                />
                <PasswordInput
                  label='Повторите пароль'
                  block
                  disabled={busy === 'submit'}
                  value={repeat}
                  error={problem('repeat')}
                  autoComplete='new-password'
                  onChange={(_, { value }) => {
                    setRepeat(value);
                    setProblems((ps) => ps.filter((p) => p.field !== 'repeat'));
                  }}
                />
              </div>
              <Typography.Text view='primary-small' color='secondary' tag='p'>
                Пароль понадобится и для подписания кредитного договора: это ключ простой электронной подписи (63-ФЗ, ст. 9).
              </Typography.Text>
            </section>

            <section className='sc-register__section'>
              <Checkbox
                label='Даю согласие на обработку персональных данных в соответствии с Федеральным законом № 152-ФЗ «О персональных данных»'
                disabled={busy === 'submit'}
                checked={form.personalDataConsent}
                error={problem('personalDataConsent')}
                onChange={(_, { checked }) => set({ personalDataConsent: checked })}
              />
              <Checkbox
                label='Подтверждаю, что вправе действовать от имени компании'
                disabled={busy === 'submit'}
                checked={form.authorityConfirmed}
                error={problem('authorityConfirmed')}
                onChange={(_, { checked }) => set({ authorityConfirmed: checked })}
              />
            </section>

            {error && (
              <Plate view='negative' title='Не удалось завершить регистрацию'>
                {error}
              </Plate>
            )}
            <Button type='submit' view='accent' block loading={busy === 'submit'} disabled={busy === 'submit'}>
              Зарегистрироваться в SigmaBank
            </Button>
          </>
        )}
        <Typography.Text view='primary-small' color='secondary' tag='p'>
          Уже есть учётная запись? <Link to={loginPath}>Войти</Link>
        </Typography.Text>
      </form>
    </div>
  );
}

function RegistrationCompanyPreview({ company, loginPath }: { company: RegistrationCompany | null; loginPath: string }) {
  if (!company) return null;
  return (
    <div className='sc-register__company'>
      <div className='sc-row'>
        <span className='sc-strong'>{company.name}</span>
        <span className='sc-muted'>{company.kindTitle}</span>
      </div>
      <div className='sc-facts'>
        <Fact label={company.kind === 'UL' ? 'ОГРН' : 'ОГРНИП'}>{company.ogrn}</Fact>
        <Fact label='Зарегистрирована'>{formatDate(company.registeredAt)}</Fact>
        <Fact label='Статус'>{company.statusTitle}</Fact>
        {company.headName && <Fact label={company.headTitle ?? 'Руководитель'}>{company.headName}</Fact>}
        {company.address && <Fact label='Адрес'>{company.address}</Fact>}
        {company.mainActivity && <Fact label='Основной вид деятельности'>{company.mainActivity}</Fact>}
      </div>
      {company.alreadyRegistered && (
        <Plate view='attention' title='Компания уже подключена к кабинету'>
          Войдите под учётной записью, созданной при подключении. <Link to={loginPath}>Перейти ко входу</Link>
        </Plate>
      )}
      {!company.active && (
        <Plate view='negative' title='Компания не действует'>
          По данным реестра компания прекратила деятельность — подключить её нельзя.
        </Plate>
      )}
    </div>
  );
}
