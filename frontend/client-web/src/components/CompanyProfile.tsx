import { Button } from '@alfalab/core-components-button';
import { Input } from '@alfalab/core-components-input';
import { Textarea } from '@alfalab/core-components-textarea';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { useEffect, useState, type FormEvent } from 'react';
import { ApiError, Card, ErrorPlate, Loading, fieldProblems, formatDateTime, type CompanyView, type FieldProblem } from '@smartcredit/shared';
import { useCompany, useRefreshCompany, useUpdateCompany } from '../api';
import { CompanyDetails } from '../pages/CompanyPage';

function editable(company: CompanyView) {
  return {
    brand: company.brand ?? '', contactPhone: company.contactPhone ?? '', contactEmail: company.contactEmail ?? '',
    website: company.website ?? '', actualAddress: company.actualAddress ?? '', description: company.description ?? '',
  };
}

export function CompanyProfile() {
  const company = useCompany();
  if (company.isLoading) return <Card title='Информация о компании'><Loading /></Card>;
  if (company.error || !company.data) return <Card title='Информация о компании'><ErrorPlate error={company.error} /><Button view='secondary' onClick={() => void company.refetch()}>Повторить загрузку</Button></Card>;
  return <CompanyProfileForm company={company.data} key={company.data.id} />;
}

function CompanyProfileForm({ company }: { company: CompanyView }) {
  const update = useUpdateCompany();
  const refresh = useRefreshCompany();
  const [form, setForm] = useState(() => editable(company));
  const [dirty, setDirty] = useState(false);
  const [saved, setSaved] = useState(false);
  const [problems, setProblems] = useState<FieldProblem[]>([]);
  useEffect(() => { if (!dirty) setForm(editable(company)); }, [company, dirty]);
  const problem = (field: string) => problems.find(item => item.field === field)?.message;
  const change = (field: keyof typeof form, value: string) => {
    setForm(current => ({ ...current, [field]: value }));
    setDirty(true);
    setSaved(false);
    setProblems(current => current.filter(item => item.field !== field));
  };
  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setSaved(false);
    setProblems([]);
    try {
      const result = await update.mutateAsync(form);
      setForm(editable(result));
      setDirty(false);
      setSaved(true);
    } catch (error) {
      if (error instanceof ApiError) setProblems(fieldProblems(error.details));
    }
  };
  return <section id='company' className='sc-stack'>
    <Card title='Информация о компании'>
      <form className='sc-stack' onSubmit={submit} noValidate>
        <Typography.Text view='primary-small' color='secondary'>Укажите название, под которым работает бизнес, контакты и расскажите о компании.</Typography.Text>
        <div className='sc-grid sc-grid--2'>
          <Input label='Название бизнеса' hint={company.shortName ?? company.fullName ?? undefined} block maxLength={200} value={form.brand} error={problem('brand')} disabled={update.isPending} onChange={(_, { value }) => change('brand', value)} />
          <Input label='Телефон компании' block inputMode='tel' autoComplete='tel' value={form.contactPhone} error={problem('contactPhone')} disabled={update.isPending} onChange={(_, { value }) => change('contactPhone', value)} />
          <Input label='Email компании' block inputMode='email' autoComplete='email' maxLength={254} value={form.contactEmail} error={problem('contactEmail')} disabled={update.isPending} onChange={(_, { value }) => change('contactEmail', value)} />
          <Input label='Сайт компании' hint='https://example.ru' block inputMode='url' autoComplete='url' maxLength={500} value={form.website} error={problem('website')} disabled={update.isPending} onChange={(_, { value }) => change('website', value)} />
        </div>
        <Input label='Фактический адрес' block autoComplete='street-address' maxLength={500} value={form.actualAddress} error={problem('actualAddress')} disabled={update.isPending} onChange={(_, { value }) => change('actualAddress', value)} />
        <Textarea label='О компании' aria-label='О компании' block minRows={3} maxLength={2000} value={form.description} error={problem('description')} disabled={update.isPending} onChange={(_, { value }) => change('description', value)} />
        {update.error && <ErrorPlate error={update.error} title='Не удалось сохранить данные компании' />}
        {saved && <Plate view='positive' title='Данные компании сохранены'>Изменения доступны в вашем профиле.</Plate>}
        <div><Button type='submit' view='accent' loading={update.isPending} disabled={update.isPending || !dirty}>Сохранить данные компании</Button></div>
      </form>
    </Card>
    <Card title={`Сведения из ${company.source.register}`} aside={<Button view='secondary' size={40} loading={refresh.isPending} disabled={update.isPending || refresh.isPending} onClick={() => refresh.mutate()}>Обновить из реестра</Button>}>
      <Typography.Text view='primary-small' color='secondary'>Реквизиты, руководство и виды деятельности получены из {company.source.register}. Последнее обновление: {formatDateTime(company.source.syncedAt)}.</Typography.Text>
      {company.source.message && <Plate view='attention' title='Сведения из реестра'>{company.source.message}</Plate>}
      {refresh.error && <ErrorPlate error={refresh.error} />}
    </Card>
    <CompanyDetails c={company} />
  </section>;
}
