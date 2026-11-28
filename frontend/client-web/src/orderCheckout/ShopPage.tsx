import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, formatMoney, Loading, ThemeButton } from '@smartcredit/shared';
import { Link, useNavigate } from 'react-router';
import { orderPath, useCatalog, type Catalog } from './api';
import { OrderComposer } from './OrderComposer';
import machinePhoto from './storefront/cnc.webp';
import './storefront/storefront.css';

function StoreHeader({ name }: { name: string }) {
  return <header className='store-header'>
    <div className='store-wrap store-header__inner'>
      <Link to='/shop' className='store-brand'>
        <span className='store-brand__mark' aria-hidden='true'><i /><i /><i /></span>{name}
      </Link>
      <nav aria-label='Кабинет магазина' className='store-nav'>
        <Link to='/sales/login'>Кабинет агента</Link><ThemeButton />
      </nav>
    </div>
  </header>;
}

function Product({ catalog, retry }: { catalog: Catalog; retry: () => void }) {
  const base = catalog.items.find((item) => item.sku === 'CNC_BASE');
  const module = catalog.items.find((item) => item.sku === 'FEEDER');
  if (!base) return <div className='sc-card sc-stack' role='status'>
    <p>Состав и цены сейчас недоступны. Обновите каталог.</p><div><Button view='secondary' onClick={retry}>Повторить загрузку</Button></div>
  </div>;
  return <article className='store-product'>
    <div className='store-photo'><img src={machinePhoto} alt='Промышленный станок с ЧПУ в заводском цехе' fetchPriority='high' /></div>
    <div className='store-purchase'>
      <p className='store-category'>Промышленное оборудование</p>
      <h1>{base.name.replace(/ и обязательная установка$/u, '')}</h1>
      <div className='store-base-price'><strong>{formatMoney(base.unitPriceRub)}</strong><span>С обязательной установкой</span></div>
      {module && <dl className='store-details'>
        <div><dt>{module.name}</dt><dd>+ {formatMoney(module.unitPriceRub)}</dd></div>
        <div className='store-details__total'><dt>Комплект с модулем</dt><dd>{formatMoney(base.unitPriceRub + module.unitPriceRub)}</dd></div>
      </dl>}
      <Link to='/shop/checkout' className='store-cta'>Выбрать комплектацию <span aria-hidden='true'>→</span></Link>
      <p className='store-payment'>В заказе можно оплатить по счёту или рассчитать кредит SigmaBank.</p>
    </div>
  </article>;
}

export function ShopPage() {
  const catalog = useCatalog();
  return <div className='storefront'>
    <StoreHeader name={catalog.data?.merchantName ?? 'Магазин оборудования'} />
    <main className='store-wrap store-main'>
      {catalog.isPending ? <Loading text='Загружаем товар…' /> :
        catalog.error || !catalog.data ? <div className='sc-card sc-stack'>
          <ErrorPlate error={catalog.error} title='Не удалось загрузить каталог' />
          <div><Button view='secondary' onClick={() => void catalog.refetch()}>Повторить загрузку</Button></div>
        </div> : <Product catalog={catalog.data} retry={() => void catalog.refetch()} />}
    </main>
  </div>;
}

export function ShopCheckoutPage() {
  const catalog = useCatalog();
  const navigate = useNavigate();
  return <div className='storefront'>
    <StoreHeader name={catalog.data?.merchantName ?? 'Магазин оборудования'} />
    <main className='store-wrap store-checkout'>
      <Link className='store-back' to='/shop'><span aria-hidden='true'>← </span>Вернуться к товару</Link>
      <h1>Комплектация заказа</h1>
      <Card><OrderComposer source='SHOP' onCreated={({ token }) => navigate(orderPath(token))} /></Card>
    </main>
  </div>;
}
