import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useState, type FormEvent } from 'react';
import { ApiError, Card, MobilePhoneInput, Page, fieldProblems, useAuth, unwrap, type FieldProblem, type TokenResponse } from '@smartcredit/shared';
import { CompanyProfile } from '../components/CompanyProfile';

export function ProfilePage() {
  const { api, user, startSession } = useAuth();
  const [fullName, setFullName] = useState(user?.fullName ?? '');
  const [position, setPosition] = useState(user?.position ?? '');
  const [phone, setPhone] = useState(user?.phone ?? '');
  const [email, setEmail] = useState(user?.email ?? '');
  const [problems, setProblems] = useState<FieldProblem[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setFullName(user?.fullName ?? '');
    setPosition(user?.position ?? '');
    setPhone(user?.phone ?? '');
    setEmail(user?.email ?? '');
  }, [user]);

  const problem = (field: string) => problems.find(item => item.field === field)?.message;
  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setSaving(true);
    setSaved(false);
    setError(null);
    setProblems([]);
    try {
      const response: TokenResponse = await unwrap(api.PUT('/api/v1/auth/profile', {
        body: { fullName, position, phone, email },
      }));
      startSession(response);
      setFullName(response.user.fullName);
      setPosition(response.user.position ?? '');
      setPhone(response.user.phone ?? '');
      setEmail(response.user.email ?? '');
      setSaved(true);
    } catch (cause) {
      if (cause instanceof ApiError) {
        setProblems(fieldProblems(cause.details));
        setError(cause.message);
      } else setError('Не удалось сохранить профиль');
    } finally {
      setSaving(false);
    }
  };

  return <Page title='Мой профиль' subtitle='Личные данные и информация о компании'>
    <div className='sc-stack'>
      <Card title='Личные данные'>
      <form className='sc-stack' onSubmit={submit}>
        <div className='sc-grid sc-grid--2'>
          <Input label='Фамилия, имя и отчество' block autoComplete='name' disabled={saving} value={fullName} error={problem('fullName')} onChange={(_, { value }) => setFullName(value)} />
          <Input label='Должность' block autoComplete='organization-title' disabled={saving} value={position} error={problem('position')} onChange={(_, { value }) => setPosition(value)} />
          <MobilePhoneInput label='Мобильный телефон' hint='+7 (900) 253-34-43' block autoComplete='tel' disabled={saving} value={phone} error={problem('phone')} onChange={setPhone} />
          <Input label='Email' block inputMode='email' autoComplete='email' disabled={saving} value={email} error={problem('email')} onChange={(_, { value }) => setEmail(value)} />
        </div>
        {error && <Plate view='negative' title='Не удалось сохранить профиль'>{error}</Plate>}
        {saved && <Plate view='positive' title='Изменения сохранены'>Данные профиля обновлены.</Plate>}
        <Typography.Text view='primary-small' color='secondary'>Логин изменить нельзя. Для смены адреса email он должен быть свободен.</Typography.Text>
        <Button type='submit' view='accent' loading={saving} disabled={saving}>Сохранить изменения</Button>
      </form>
      </Card>
    <CompanyProfile />
    </div>
  </Page>;
}
