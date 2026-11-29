import { Checkbox } from '@alfalab/core-components-checkbox';
import { Button } from '@alfalab/core-components-button';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { Card, COLLATERAL_TITLES, ErrorPlate, Fact, formatAge, formatMoney, formatMonths, Loading, type CompanyView } from '@smartcredit/shared';
import type { LocalDraft } from '../../hooks/useDraftAutosave';

interface Props {
  draft: LocalDraft;
  company: CompanyView | undefined;
  companyError: unknown;
  onRetryCompany: () => void;
  productName: string | undefined;
  requiredDocuments: string[];
  problemFor: (field: string) => string | undefined;
  onBkiConsentChange: (checked: boolean) => void;
  onDataAccuracyChange: (checked: boolean) => void;
}

export function DraftReviewStep({
  draft, company, companyError, onRetryCompany, productName, requiredDocuments, problemFor, onBkiConsentChange, onDataAccuracyChange,
}: Props) {
  const f = draft.form;
  return (
    <>
      <Card title='Компания'>
        {company ? (
          <div className='sc-facts'>
            <Fact label='Наименование'>{company.displayName}</Fact>
            <Fact label='ИНН'>{company.inn}</Fact>
            <Fact label='В бизнесе'>{formatAge(company.businessAgeMonths)}</Fact>
            <Fact label='Вид деятельности'>
              {company.mainActivity ? `${company.mainActivity.code} — ${company.mainActivity.name}` : '—'}
            </Fact>
          </div>
        ) : companyError ? <div className='sc-stack'><ErrorPlate error={companyError} title='Не удалось загрузить компанию' /><Button view='secondary' onClick={onRetryCompany}>Повторить загрузку компании</Button></div> : (
          <Loading />
        )}
        <Typography.Text view='primary-small' color='secondary'>
          Сведения подставлены из {company?.source.register ?? 'реестра'} — вводить их не нужно.
        </Typography.Text>
      </Card>
      <Card title='Условия и финансы'>
        <div className='sc-facts'>
          <Fact label='Продукт'>{productName}</Fact>
          <Fact label='Сумма и срок'>
            {formatMoney(draft.amount, 2)} · {formatMonths(draft.termMonths)}
          </Fact>
          <Fact label='Выручка за год'>{formatMoney(f.finance?.annualRevenue)}</Fact>
          <Fact label='Платежи по кредитам'>{formatMoney(f.finance?.monthlyLoanPayments)} в месяц</Fact>
          {f.collateral?.type && (
            <Fact label='Залог'>
              {COLLATERAL_TITLES[f.collateral.type] ?? f.collateral.type} · {formatMoney(f.collateral.value)}
            </Fact>
          )}
          {f.guarantee?.ownerGuarantee && <Fact label='Поручительство'>собственник бизнеса</Fact>}
        </div>
        {requiredDocuments.length > 0 && (
          <Plate view='common' title='Понадобятся документы'>
            {requiredDocuments.join('; ')}. Если банку они понадобятся, запрос придёт сюда, в кабинет.
          </Plate>
        )}
      </Card>
      <Card title='Согласия'>
        <Checkbox
          label='Согласен на получение банком моей кредитной истории из бюро кредитных историй (218-ФЗ «О кредитных историях»)'
          checked={draft.bkiConsent}
          error={problemFor('bkiConsent')}
          onChange={(_, { checked }) => onBkiConsentChange(checked)}
        />
        <Checkbox
          label='Подтверждаю, что сведения в заявке достоверны'
          checked={f.confirmations?.dataAccurate ?? false}
          error={problemFor('form.confirmations.dataAccurate')}
          onChange={(_, { checked }) => onDataAccuracyChange(checked)}
        />
      </Card>
    </>
  );
}
