import { Button } from '@alfalab/core-components-button';
import { Checkbox } from '@alfalab/core-components-checkbox';
import { Input } from '@alfalab/core-components-input';
import { PasswordInput } from '@alfalab/core-components-password-input';
import { Plate } from '@alfalab/core-components-plate';
import { Select } from '@alfalab/core-components-select';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useLayoutEffect, useRef, useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import {
  ApiError,
  API_AVAILABLE,
  Fact,
  MobilePhoneInput,
  apiFetch,
  formatDate,
  fieldProblems,
  useAuth,
  useFormDraft,
  type FieldProblem,
  type RegistrationCompany,
  type RegistrationRequest,
} from '@smartcredit/shared';
import { findRegistrationCompany, useCompanyLookup } from '../hooks/useCompanyLookup';
import { registrationDestinations, saveTracking } from './registrationTracking';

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

function registrationSubmission(value: unknown): { id: string; accessToken: string } {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new ApiError(0, 'INVALID_RESPONSE', 'Не удалось получить номер заявки');
  const record = value as Record<string, unknown>;
  if (typeof record['id'] !== 'string' || typeof record['accessToken'] !== 'string') {
    throw new ApiError(0, 'INVALID_RESPONSE', 'Не удалось получить номер заявки');
  }
  return { id: record['id'], accessToken: record['accessToken'] };
}

/** Подключение компании к кабинету: компания по ИНН из ЕГРЮЛ/ЕГРИП, представитель, вход, согласия. */
export function RegisterPage({ successPath, loginPath }: { successPath?: string; loginPath?: string }) {
  const destinations = registrationDestinations(successPath);
  const login = loginPath ?? destinations.login;
  const { user } = useAuth();
  const navigate = useNavigate();
  const { password: _password, personalDataConsent: _consent, authorityConfirmed: _authority, ...textDefaults } = EMPTY;
  const { values: fields, setValues: setFields, clear: clearDraft } = useFormDraft('registration', textDefaults);
  const [credentials, setCredentials] = useState({ password: '', personalDataConsent: false, authorityConfirmed: false });
  const form: RegistrationRequest = { ...fields, ...credentials };
  const [repeat, setRepeat] = useState('');
  const { state: registry, search, reset } = useCompanyLookup(findRegistrationCompany);
  const company = registry.status === 'found' && registry.inn === form.inn ? registry.company : null;
  const [passportSpread, setPassportSpread] = useState<File | null>(null);
  const positionDraft = useFormDraft('registration-position', { other: false });
  const otherPosition = positionDraft.values.other;
  const setOtherPosition = (other: boolean) => positionDraft.setField('other', other);
  const [problems, setProblems] = useState<FieldProblem[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const busy = isSubmitting ? 'submit' : registry.status === 'loading' ? 'lookup' : null;
  const submitting = useRef(false);

  useEffect(() => { if (!user && form.inn) void lookup(true); }, []);

  const formRef = useRef<HTMLFormElement>(null);
  const focusAfterSubmit = useRef(false);
  useLayoutEffect(() => {
    if (!focusAfterSubmit.current || isSubmitting) return;
    focusAfterSubmit.current = false;
    const first = formRef.current?.querySelector<HTMLElement>('[aria-invalid="true"]');
    if (first) {
      first.focus({ preventScroll: true });
      first.scrollIntoView({ block: 'center', inline: 'nearest' });
    }
  }, [problems, isSubmitting]);

  if (user) return <Navigate to={destinations.success} replace />;

  const problem = (field: string) => problems.find((p) => p.field === field)?.message;
  const fieldError = (field: string) => {
    const message = problem(field);
    return { error: message, 'aria-invalid': Boolean(message) };
  };
  const set = (patch: Partial<RegistrationRequest>) => {
    const { password, personalDataConsent, authorityConfirmed, ...text } = patch;
    setFields(current => ({ ...current, ...text }));
    setCredentials(current => ({ ...current,
      ...(password !== undefined ? { password } : {}),
      ...(personalDataConsent !== undefined ? { personalDataConsent } : {}),
      ...(authorityConfirmed !== undefined ? { authorityConfirmed } : {}),
    }));
    const touched = Object.keys(patch);
    setProblems((ps) => ps.filter((p) => !touched.includes(p.field)));
  };

  async function lookup(restoring = false) {
    if (!API_AVAILABLE) return;
    const inn = form.inn;
    if (inn.length !== 10 && inn.length !== 12) {
      setProblems((ps) => [...ps.filter((p) => p.field !== 'inn'), { field: 'inn', message: 'Введите ИНН из 10 или 12 цифр' }]);
      return;
    }
    setError(null);
    setProblems((ps) => ps.filter((p) => p.field !== 'inn'));
    const found = await search(inn);
    if (!found) return;
    if (!restoring) {
      setOtherPosition(false);
      set({ position: found.positions[0] ?? '' });
      prefillHead(found, found.positions[0] ?? '');
    }
  };

  /** Руководитель или сам ИП — ФИО берём из реестра, если поля ещё пустые. */
  const prefillHead = (c: RegistrationCompany, position: string) => {
    if (position !== c.positions[0] || !c.headName) return;
    const [lastName = '', firstName = '', ...rest] = c.headName.trim().split(/\s+/).filter(Boolean)
      .map((w) => w.charAt(0).toUpperCase() + w.slice(1).toLowerCase());
    setFields((f) => (f.lastName || f.firstName ? f : { ...f, lastName, firstName, middleName: rest.join(' ') }));
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!API_AVAILABLE || submitting.current) return;
    if (!passportSpread) {
      focusAfterSubmit.current = true;
      setProblems((ps) => [...ps.filter((p) => p.field !== 'passportSpread'), { field: 'passportSpread', message: 'Загрузите одно фото разворота паспорта со страницами 2 и 3' }]);
      return;
    }
    if (form.password !== repeat) {
      focusAfterSubmit.current = true;
      setProblems((ps) => [...ps, { field: 'repeat', message: 'Пароли не совпадают' }]);
      return;
    }
    submitting.current = true;
    setIsSubmitting(true);
    setError(null);
    try {
      const body = new FormData();
      body.append('request', new Blob([JSON.stringify(form)], { type: 'application/json' }), 'request.json');
      body.append('passportSpread', passportSpread, passportSpread.name);
      const response = await apiFetch('/auth/register', registrationSubmission, { method: 'POST', body });
      saveTracking(response, destinations.success);
      clearDraft();
      positionDraft.clear();
      navigate('/registration/pending', { replace: true });
    } catch (err) {
      const details = err instanceof ApiError ? fieldProblems(err.details) : [];
      if (err instanceof ApiError && details.length > 0) {
        focusAfterSubmit.current = true;
        setProblems(details);
        setError(err.code === 'VALIDATION_ERROR' ? 'Проверьте поля, отмеченные красным' : err.message);
      } else {
        setError(err instanceof ApiError ? err.message : 'Не удалось зарегистрироваться');
      }
    } finally {
      submitting.current = false;
      setIsSubmitting(false);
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
      <form ref={formRef} className='sc-card sc-register__form' onSubmit={submit} noValidate>
        {!API_AVAILABLE && <Plate view='negative' title='Сервер кабинета не подключён'>Регистрация временно недоступна.</Plate>}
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
              aria-invalid={Boolean(problem('inn')) || registry.status === 'error'}
              error={problem('inn') ?? (registry.status === 'error' ? registry.error.message : undefined)}
              onChange={(_, { value }) => {
                reset();
                set({ inn: value.replace(/\D/g, '') });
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
          <Typography.Text view='secondary-small' color='secondary' tag='p'>
            Для организации укажите её 10-значный ИНН, для ИП — 12-значный ИНН предпринимателя. Личный ИНН руководителя организации не заменяет ИНН компании.
          </Typography.Text>
          <RegistrationCompanyPreview company={company} loginPath={login} />
        </section>

        {canSubmit && (
          <>
            <section className='sc-register__section'>
              <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
                2. Представитель компании
              </Typography.Title>
              <div className='sc-grid sc-grid--3'>
                <Input label='Фамилия' block disabled={busy === 'submit'} value={form.lastName} {...fieldError('lastName')} autoComplete='family-name' onChange={(_, { value }) => set({ lastName: value })} />
                <Input label='Имя' block disabled={busy === 'submit'} value={form.firstName} {...fieldError('firstName')} autoComplete='given-name' onChange={(_, { value }) => set({ firstName: value })} />
                <Input
                  label='Отчество'
                  hint='Если есть'
                  block
                  disabled={busy === 'submit'}
                  value={form.middleName ?? ''}
                  {...fieldError('middleName')}
                  autoComplete='additional-name'
                  onChange={(_, { value }) => set({ middleName: value })}
                />
              </div>
              <div className='sc-grid sc-grid--3'>
                <Select
                  label='Должность'
                  block
                  disabled={busy === 'submit'}
                  options={[...company.positions.map((p) => ({ key: p, content: p })), { key: '__other', content: 'Другое' }]}
                  selected={otherPosition ? '__other' : form.position || null}
                  fieldProps={{ 'aria-invalid': !otherPosition && Boolean(problem('position')) }}
                  {...(!otherPosition && problem('position') ? { error: problem('position') } : {})}
                  onChange={({ selected }) => {
                    if (!selected) return;
                    const other = selected.key === '__other';
                    setOtherPosition(other);
                    set({ position: other ? '' : selected.key });
                    if (!other) prefillHead(company, selected.key);
                  }}
                />
                <MobilePhoneInput
                  label='Мобильный телефон'
                  hint='+7 (900) 253-34-43'
                  block
                  disabled={busy === 'submit'}
                  value={form.phone}
                  {...fieldError('phone')}
                  autoComplete='tel'
                  onChange={(value) => set({ phone: value })}
                />
                <Input label='Email' block disabled={busy === 'submit'} inputMode='email' value={form.email} {...fieldError('email')} autoComplete='email' onChange={(_, { value }) => set({ email: value })} />
              </div>
              {otherPosition && <Input label='Укажите должность' block disabled={busy === 'submit'} value={form.position} maxLength={100} {...fieldError('position')} autoComplete='organization-title' onChange={(_, { value }) => set({ position: value })} />}
            </section>

            <section className='sc-register__section'>
              <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
                3. Фото паспорта
              </Typography.Title>
              <Typography.Text view='primary-small' color='secondary' tag='p'>
                Загрузите одно чёткое фото разворота паспорта: страницы 2 и 3 должны быть целиком видны на одном снимке.
              </Typography.Text>
              <div className='sc-passport-upload'>
                <label className='sc-passport-upload__field'>
                  <span>Разворот паспорта — страницы 2 и 3</span>
                  <input type='file' aria-invalid={Boolean(problem('passportSpread'))} aria-describedby={problem('passportSpread') ? 'passport-spread-error' : undefined} accept='image/jpeg,image/png' capture='environment' disabled={busy === 'submit'} onChange={(event) => {
                    const file = event.currentTarget.files?.[0] ?? null;
                    setPassportSpread(file);
                    setProblems((ps) => ps.filter((p) => p.field !== 'passportSpread'));
                  }} />
                  {passportSpread && <small>{passportSpread.name}</small>}
                  {problem('passportSpread') && <small id='passport-spread-error' className='sc-passport-upload__error'>{problem('passportSpread')}</small>}
                </label>
              </div>
              <Typography.Text view='secondary-small' color='secondary' tag='p'>
                После перезагрузки или возврата на страницу выберите фото заново. JPG или PNG, до 5 МБ. Проверьте, чтобы текст и фотография были хорошо видны.
              </Typography.Text>
            </section>

            <section className='sc-register__section'>
              <Typography.Title tag='h2' view='xsmall' font='system' weight='bold'>
                4. Вход в кабинет
              </Typography.Title>
              <div className='sc-grid sc-grid--3'>
                <Input
                  label='Логин'
                  hint='Латинские буквы, цифры, точка, дефис'
                  block
                  disabled={busy === 'submit'}
                  value={form.login}
                  {...fieldError('login')}
                  autoComplete='username'
                  onChange={(_, { value }) => set({ login: value.trim() })}
                />
                <PasswordInput
                  label='Пароль'
                  hint='Не короче 8 символов, буквы и цифры'
                  block
                  disabled={busy === 'submit'}
                  value={form.password}
                  {...fieldError('password')}
                  autoComplete='new-password'
                  onChange={(_, { value }) => set({ password: value })}
                />
                <PasswordInput
                  label='Повторите пароль'
                  block
                  disabled={busy === 'submit'}
                  value={repeat}
                  {...fieldError('repeat')}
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
                label='Даю согласие на обработку персональных данных для проверки заявки. Фото паспорта хранится в зашифрованном виде.'
                disabled={busy === 'submit'}
                checked={form.personalDataConsent}
                {...fieldError('personalDataConsent')}
                onChange={(_, { checked }) => set({ personalDataConsent: checked })}
              />
              <Checkbox
                label='Подтверждаю, что вправе действовать от имени компании'
                disabled={busy === 'submit'}
                checked={form.authorityConfirmed}
                {...fieldError('authorityConfirmed')}
                onChange={(_, { checked }) => set({ authorityConfirmed: checked })}
              />
            </section>

            {error && (
              <Plate view='negative' title='Не удалось завершить регистрацию'>
                {error}
              </Plate>
            )}
            <Button type='submit' view='accent' block loading={busy === 'submit'} disabled={busy === 'submit' || !passportSpread}>
              Отправить заявку на проверку
            </Button>
          </>
        )}
        <Typography.Text view='primary-small' color='secondary' tag='p'>
          Уже есть учётная запись? <Link to={login}>Войти</Link>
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
