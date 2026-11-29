import { Button } from '@alfalab/core-components-button';
import { ErrorPlate, formatMoney, Loading } from '@smartcredit/shared';
import { Link } from 'react-router';
import { useCatalog, type Catalog } from './api';
import { StoreHeader } from './storefront/StoreHeader';
import machinePhoto from './storefront/cnc.webp';

type CatalogItem = Catalog['items'][number];

function PurchaseDetails({ base, feeder }: { base: CatalogItem; feeder: CatalogItem | undefined }) {
  return <div className='store-purchase'>
    <p className='store-category'>Промышленное оборудование</p>
    <h1>{base.name.replace(/ и обязательная установка$/u, '')}</h1>
    <div className='store-base-price'><strong>{formatMoney(base.unitPriceRub)}</strong><span>С обязательной установкой</span></div>
    {feeder && <dl className='store-details'>
      <div><dt>{feeder.name}</dt><dd>+ {formatMoney(feeder.unitPriceRub)}</dd></div>
      <div className='store-details__total'><dt>Комплект с модулем</dt><dd>{formatMoney(base.unitPriceRub + feeder.unitPriceRub)}</dd></div>
    </dl>}
    <Link to='/shop/checkout' className='store-cta'>Выбрать комплектацию <span aria-hidden='true'>→</span></Link>
    <p className='store-payment'>В заказе можно оплатить по счёту или рассчитать кредит SigmaBank.</p>
  </div>;
}

export function ShopPage() {
  const catalog = useCatalog();
  const base = catalog.data?.items.find((item) => item.sku === 'CNC_BASE');
  const feeder = catalog.data?.items.find((item) => item.sku === 'FEEDER');

  return <div className='storefront'>
    <StoreHeader name={catalog.data?.merchantName} />
    <main className='store-wrap store-main'>
      {catalog.error || (!catalog.isPending && !base) ? <div className='sc-card sc-stack'>
        {catalog.error ? <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
          : <p className='sc-error-message' role='status'>Состав и цены сейчас недоступны. Обновите каталог.</p>}
        <div><Button view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку</Button></div>
      </div> : <article className='store-product'>
        <div className='store-photo'>
          <img src={machinePhoto} width={1080} height={810} alt='Промышленный станок с ЧПУ в заводском цехе' fetchPriority='high' />
        </div>
        {base ? <PurchaseDetails base={base} feeder={feeder} />
          : <div className='store-loading'><Loading text='Загружаем товар…' /></div>}
      </article>}
    </main>
  </div>;
}
