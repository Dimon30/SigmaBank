import { Button } from '@alfalab/core-components-button';
import { Typography } from '@alfalab/core-components-typography';
import { Link, useNavigate } from 'react-router';
import { Card, ErrorPlate, Fact, formatAge, formatMoney, Loading, Page, StatusBadge, useAuth } from '@smartcredit/shared';
import { useApplications, useCompany } from '../api';

export function HomePage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const company = useCompany();
  const firstName = user?.fullName.split(' ')[1] ?? '';

  return (
    <div className='sigma-home-page'>
      <Page title={`Здравствуйте${firstName ? `, ${firstName}` : ''}!`} subtitle={company.data?.displayName}>
        <div className='sigma-home-stack'>
          <Card className='sc-hero sigma-home-hero'>
            <div className='sigma-home-hero-copy'>
              <div className='sigma-eyebrow'>ФИНАНСИРОВАНИЕ БИЗНЕСА</div>
              <h2 className='sigma-hero-title'>Кредит для бизнеса.<br/><span>Под ваши задачи.</span></h2>
              <Typography.Text view='primary-medium' tag='p'>
                Расскажите, на что нужны деньги — подберём подходящий кредит, посчитаем платёж и объясним условия
                простыми словами. Сведения о компании подтянем из реестров сами.
              </Typography.Text>
              <div className='sc-row'>
                <Button view='accent' onClick={() => navigate('/credit')}>
                  Подобрать кредит
                </Button>
              </div>
            </div>
            <div className='sigma-home-hero-visual' aria-hidden='true'>
              <img className='sigma-hero-art' src={`${import.meta.env.BASE_URL}assets/loop.png`} alt='' />
            </div>
          </Card>

          <HomeApplications />
          <HomeCompany company={company} />
        </div>
      </Page>
    </div>
  );
}

function HomeApplications() {
  const applications = useApplications();
  const navigate = useNavigate();
  const active = (applications.data ?? []).filter((a) => !['DECLINED', 'CANCELLED'].includes(a.status)).slice(0, 3);
  return (
    <Card title='Мои заявки' aside={
      <div className='sc-row'>
        <Link to='/applications'>Все заявки</Link>
        <Link to='/applications?section=possible'>Возможные заявки от агента</Link>
      </div>
    }>
      {applications.isLoading && <Loading />}
      {applications.error && <ErrorPlate error={applications.error} />}
      {applications.data && active.length === 0 && (
        <Typography.Text view='primary-medium' color='secondary'>
          У вас пока нет активных заявок.
        </Typography.Text>
      )}
      {active.map((a) => (
        <button key={a.id} className='sc-app-row' onClick={() => navigate(`/applications/${a.id}`)}>
          <div className='sc-app-row__main'>
            <span className='sc-app-row__title'>
              {a.productName ?? 'Продукт не выбран'} · {formatMoney(a.amount)}
            </span>
            <span className='sc-muted'>
              {a.number} · {a.stage.nextStep ?? a.stage.description}
            </span>
          </div>
          <StatusBadge status={a.status} title={a.stage.title} />
        </button>
      ))}
    </Card>
  );
}

function HomeCompany({ company }: { company: ReturnType<typeof useCompany> }) {
  return (
    <Card title='Компания' className='sigma-home-company' aside={<Link to='/company'>Подробнее</Link>}>
      {company.isLoading && <Loading />}
      {company.error && <ErrorPlate error={company.error} />}
      {company.data && (
        <div className='sc-facts'>
          <Fact label='ИНН'>{company.data.inn}</Fact>
          <Fact label='В бизнесе'>{formatAge(company.data.businessAgeMonths)}</Fact>
          <Fact label='Основной вид деятельности'>
            {company.data.mainActivity ? `${company.data.mainActivity.code} — ${company.data.mainActivity.name}` : '—'}
          </Fact>
          <Fact label='Источник'>{company.data.source.register} (по формату ФНС)</Fact>
        </div>
      )}
    </Card>
  );
}
