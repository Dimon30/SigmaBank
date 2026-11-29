import { Button } from '@alfalab/core-components-button';
import { Card, ErrorPlate, Fact, formatDateTime, Loading, type InPersonDraftView, type ProductView } from '@smartcredit/shared';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { useCompany, useProducts } from '../api';
import { referralNumber } from '../referrals/presentation';
import { DraftDetails } from './DraftDetails';
import { usePossibleActions, usePossibleApplications } from './api';

function PossibleItem({ item, product, onDecline }: {
  item: InPersonDraftView; product: ProductView | undefined; onDecline: () => void;
}) {
  const navigate = useNavigate();
  const { accept, decline } = usePossibleActions(item.id);
  const [confirmDecline, setConfirmDecline] = useState(false);
  const order = Boolean(item.purchaseOrder);
  const busy = accept.isPending || decline.isPending;
  return <li className='sc-stack'>
    {order ? <>
      <strong>Заказ для вашей компании</strong>
      <Fact label='Агент'>{item.agentName}</Fact>
    </> : <strong>Черновик от {item.agentName}</strong>}
    <span className='sc-muted'>№ {referralNumber(item.id)} · {formatDateTime(item.createdAt)} · ИНН {item.inn}</span>
    <DraftDetails draft={item} product={product} />
    {accept.error && <ErrorPlate error={accept.error} title={order ? 'Не удалось открыть заказ' : 'Не удалось открыть черновик'} />}
    {decline.error && <ErrorPlate error={decline.error} title={order ? 'Не удалось отклонить заказ' : 'Не удалось отклонить черновик'} />}
    {confirmDecline ? <>
      <p>{order ? 'Убрать этот заказ из возможных заявок?' : 'Убрать этот черновик из возможных заявок?'}</p>
      <div className='sc-row'>
        <Button size={40} view='secondary' disabled={busy} loading={decline.isPending}
          onClick={() => decline.mutate(undefined, { onSuccess: onDecline })}>{order ? 'Отклонить заказ' : 'Отклонить черновик'}</Button>
        <Button size={40} view='text' disabled={busy} onClick={() => setConfirmDecline(false)}>Назад</Button>
      </div>
    </> : <div className='sc-row'>
      <Button size={40} view='accent' disabled={busy} loading={accept.isPending}
        onClick={() => accept.mutate(undefined, { onSuccess: data => navigate('/applications/' + data.applicationId) })}>
        Продолжить оформление
      </Button>
      <Button size={40} view='secondary' disabled={busy} onClick={() => setConfirmDecline(true)}>{order ? 'Это не наш заказ' : 'Это не моя заявка'}</Button>
    </div>}
  </li>;
}

function NoPendingDrafts() {
  const company = useCompany();
  return <>
    <p>{company.data ? `Для компании с ИНН ${company.data.inn} нет очных черновиков, ожидающих принятия.`
      : 'Для вашей компании нет очных черновиков, ожидающих принятия.'}</p>
    <p>Если встреча уже прошла, сверьте ИНН с номером, который указал агент. Принятый черновик ищите в личных заявках.</p>
    <Link to='/applications'>Открыть мои черновики и заявки</Link>
  </>;
}

export function PossibleApplications({ query }: { query: ReturnType<typeof usePossibleApplications> }) {
  const products = useProducts();
  const [feedback, setFeedback] = useState('');
  return <Card title='Возможные заявки' aside={
    <Button size={32} view='secondary' loading={query.isFetching} onClick={() => void query.refetch()}>Обновить</Button>
  }>
    <div className='sc-stack'>
      {query.isPending && <Loading text='Загружаем возможные заявки…' />}
      {query.error && <ErrorPlate error={query.error} title='Не удалось загрузить возможные заявки' />}
      {!query.error && query.data && (!query.data.authorityConfirmed
        ? <div><p>Возможные заявки появятся, когда банк подтвердит ваше право представлять компанию.</p>
            <p>Это отдельная проверка после регистрации. Список обновится автоматически.</p></div>
        : query.data.items.length === 0
          ? <NoPendingDrafts />
          : <>
              <p>
                Проверьте условия, переданные агентом для вашей компании. Нажмите «Продолжить оформление», чтобы сохранить
                черновик в разделе «Мои черновики и заявки». Вы сами отправите его в банк после проверки.
              </p>
              <ul className='referral-list'>{query.data.items.map(item =>
                <PossibleItem key={item.id} item={item} product={products.data?.find(p => p.code === item.productCode)}
                  onDecline={() => setFeedback(item.purchaseOrder ? 'Заказ отклонён.' : 'Черновик отклонён.')} />)}</ul>
            </>)}
      {feedback && <p role='status'>{feedback}</p>}
    </div>
  </Card>;
}
