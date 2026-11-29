import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { Card, ErrorPlate, Fact, formatAge, formatDate, formatDateTime, formatMoney, Loading, Page, type CompanyView } from '@smartcredit/shared';
import { useCompany, useRefreshCompany } from '../api';

export function CompanyPage() {
  const { data: c, isLoading, error } = useCompany();
  const refresh = useRefreshCompany();
  if (isLoading) return <Page title='Компания'><Loading /></Page>;
  if (error || !c) return <Page title='Компания'><ErrorPlate error={error} /></Page>;

  return (
    <Page
      title={c.displayName}
      subtitle={c.fullName ?? undefined}
      actions={
        <Button view='secondary' size={48} loading={refresh.isPending} onClick={() => refresh.mutate()}>
          Обновить из {c.source.register}
        </Button>
      }
    >
      <div className='sc-stack'>
        <Plate view={c.source.available ? 'common' : 'attention'} title={`Сведения из ${c.source.register}`}>
          {c.source.message ?? `${c.source.format}. Получены ${formatDateTime(c.source.syncedAt)}.`}
        </Plate>

        {refresh.error && <ErrorPlate error={refresh.error} title='Не удалось обновить данные компании' />}
        <CompanyDetails c={c} />
      </div>
    </Page>
  );
}

export function CompanyDetails({ c }: { c: CompanyView }) {
  return <>
    <Card title='Реквизиты компании'>
      <div className='sc-facts'>
        <Fact label='Полное наименование'>{c.fullName}</Fact>
        <Fact label='Краткое наименование'>{c.shortName}</Fact>
        <Fact label='Тип компании'>{c.kindTitle}</Fact>
      </div>
    </Card>
    <CompanyRegistration c={c} />
    <CompanyOwnership c={c} />
  </>;
}

function CompanyRegistration({ c }: { c: CompanyView }) {
  return (
    <Card title='Регистрация'>
      <div className='sc-facts'>
        <Fact label={c.kindTitle === 'Юридическое лицо' ? 'ИНН / КПП' : 'ИНН'}>{c.kpp ? `${c.inn} / ${c.kpp}` : c.inn}</Fact>
        <Fact label={c.kind === 'UL' ? 'ОГРН' : 'ОГРНИП'}>{c.ogrn}</Fact>
        <Fact label='Дата регистрации'>{formatDate(c.registeredAt)}</Fact>
        <Fact label='В бизнесе'>{formatAge(c.businessAgeMonths)}</Fact>
        <Fact label='Статус'>{c.statusTitle}</Fact>
        <Fact label='Регион'>{[c.region, c.locality].filter(Boolean).join(', ') || '—'}</Fact>
        <Fact label='Налоговый орган'>{c.taxAuthority}</Fact>
        {c.authorizedCapital != null && <Fact label='Уставный капитал'>{formatMoney(c.authorizedCapital)}</Fact>}
      </div>
    </Card>
  );
}

function CompanyOwnership({ c }: { c: CompanyView }) {
  return (
    <div className='sc-grid sc-grid--2'>
      <Card title='Руководство и собственники'>
        <Fact label={c.headTitle ?? 'Руководитель'}>{c.headName}</Fact>
        {c.founders.map((f) => (
          <Fact key={f.name} label='Учредитель'>
            {f.name}
            {f.sharePercent != null ? ` — ${f.sharePercent}%` : ''}
          </Fact>
        ))}
        {c.kind === 'IP' && (
          <Typography.Text view='primary-small' color='secondary'>
            У индивидуального предпринимателя нет учредителей — он сам ведёт бизнес.
          </Typography.Text>
        )}
      </Card>
      <Card title='Виды деятельности (ОКВЭД 2)'>
        {c.mainActivity && (
          <Fact label={`Основной · раздел ${c.mainActivity.section ?? '—'}`}>
            {c.mainActivity.code} — {c.mainActivity.name}
          </Fact>
        )}
        {c.extraActivities.map((a) => (
          <Fact key={a.code} label='Дополнительный'>
            {a.code} — {a.name}
          </Fact>
        ))}
      </Card>
    </div>
  );
}
