import { Checkbox } from '@alfalab/core-components-checkbox';
import { Plate } from '@alfalab/core-components-plate';
import { Select } from '@alfalab/core-components-select';
import { Textarea } from '@alfalab/core-components-textarea';
import { Typography } from '@alfalab/core-components-typography';
import { Card, COLLATERAL_TITLES, type ApplicationForm } from '@smartcredit/shared';
import { MoneyField } from '../MoneyField';

const COLLATERAL_TYPES = (['EQUIPMENT', 'VEHICLE', 'REAL_ESTATE'] as const).map(key => ({ key, content: COLLATERAL_TITLES[key] }));

interface Props {
  productName: string | undefined;
  showNoSecurity: boolean;
  showCollateral: boolean;
  showGuarantee: boolean;
  collateralDescription: string;
  collateral: ApplicationForm['collateral'];
  ownerGuarantee: boolean;
  problemFor: (field: string) => string | undefined;
  onCollateralChange: (collateral: NonNullable<ApplicationForm['collateral']>) => void;
  onGuaranteeChange: (checked: boolean) => void;
  onInputProblem: (field: string, message: string | undefined) => void;
}

export function DraftCollateralStep({
  productName, showNoSecurity, showCollateral, showGuarantee, collateralDescription, collateral, ownerGuarantee,
  problemFor, onCollateralChange, onGuaranteeChange, onInputProblem,
}: Props) {
  return (
    <Card title='Обеспечение'>
      {showNoSecurity && (
        <Plate view='positive' title='Обеспечение не нужно'>
          Для продукта «{productName ?? '—'}» залог и поручительство не требуются.
        </Plate>
      )}
      {showCollateral && (
        <>
          <Typography.Text view='primary-medium' color='secondary'>
            {collateralDescription}
          </Typography.Text>
          <div className='sc-grid sc-grid--2'>
            <Select
              label='Что будет в залоге'
              block
              options={COLLATERAL_TYPES}
              selected={collateral?.type ?? null}
              error={problemFor('form.collateral.type')}
              onChange={({ selected }) =>
                onCollateralChange({ type: COLLATERAL_TYPES.find(option => option.key === selected?.key)?.key ?? null })
              }
            />
            <MoneyField
              label='Примерная стоимость'
              value={collateral?.value}
              error={problemFor('form.collateral.value')}
              onValidationChange={(message) => onInputProblem('form.collateral.value', message)}
              onChange={(value) => onCollateralChange({ value })}
            />
          </div>
          <Textarea
            label='Описание (марка, модель, адрес)'
            aria-label='Описание (марка, модель, адрес)'
            block
            minRows={2}
            maxLength={2000}
            error={problemFor('form.collateral.description')}
            value={collateral?.description ?? ''}
            onChange={(_, { value }) => onCollateralChange({ description: value })}
          />
        </>
      )}
      {showGuarantee && (
        <Checkbox
          label='Собственник бизнеса готов стать поручителем'
          checked={ownerGuarantee}
          error={problemFor('form.guarantee.ownerGuarantee')}
          onChange={(_, { checked }) => onGuaranteeChange(checked)}
        />
      )}
    </Card>
  );
}
