import { Button } from '@alfalab/core-components-button';
import { Fact } from '@smartcredit/shared';
import type { CompanyLookupState, SalesCompany } from '../hooks/useCompanyLookup';

interface Props {
  state: CompanyLookupState<SalesCompany>;
  valid: boolean;
  showRepresentative: boolean;
  onRetry: () => void;
}

function RegistryResult({ state, valid, showRepresentative, onRetry }: Props) {
  if (!valid) return <p>Введите ИНН, чтобы увидеть сведения из реестра.</p>;
  if (state.status === 'idle' || state.status === 'loading') return <p role='status'>Ищем сведения по ИНН…</p>;
  if (state.status === 'error') {
    if (state.error.code === 'REGISTRY_NOT_FOUND') return <p role='status'>Бизнес с таким ИНН не найден</p>;
    if (state.error.code === 'BAD_INN') return <p role='status'>Проверьте цифры ИНН и введите его ещё раз.</p>;
    return <>
      <p role='status'>Не удалось получить сведения о бизнесе</p>
      <Button type='button' view='secondary' size={32} onClick={onRetry}>Повторить поиск</Button>
    </>;
  }

  const company = state.company;
  return <>
    <strong>{company.name}</strong>
    <div className='sc-facts'>
      <Fact label='Вид бизнеса'>{company.kind === 'UL' ? 'Юридическое лицо' : 'Индивидуальный предприниматель'}</Fact>
      <Fact label='Статус'>{company.active ? 'Действует' : 'Действующий статус не подтверждён'}</Fact>
      <Fact label='ИНН'>{company.inn}</Fact>
      <Fact label={company.kind === 'UL' ? 'ОГРН' : 'ОГРНИП'}>{company.ogrn}</Fact>
      {showRepresentative && <Fact label={company.kind === 'UL' ? 'Руководитель по реестру' : 'Предприниматель по реестру'}>
        {company.representativeName?.trim() || 'ФИО в реестре не указано'}
      </Fact>}
    </div>
    {showRepresentative && company.active && !company.representativeName?.trim() && <>
      <p>Пока в реестре нет ФИО, сверить паспорт нельзя. Попробуйте обновить сведения через несколько минут.</p>
      <Button type='button' view='secondary' size={32} onClick={onRetry}>Обновить сведения по ИНН</Button>
    </>}
    {!company.active && <p>Оформление доступно только для действующего бизнеса.</p>}
  </>;
}

export function CompanyLookupPreview(props: Props) {
  return <section className='in-person-registry' aria-label='Сведения о бизнесе' aria-live='polite'>
    <h3>Сведения о бизнесе</h3>
    <RegistryResult {...props} />
  </section>;
}
