import { useQuery } from '@tanstack/react-query';
import { Card, ErrorPlate, unwrap, useAuth } from '@smartcredit/shared';
import { Link } from 'react-router';
import { identityKey, retryPrivateQuery } from '../identityKey';
import { sharedPurchasesPath } from './api';

export function SharedPurchases() {
  const { api, user } = useAuth();
  const { data, error, refetch } = useQuery({
    queryKey: identityKey('shared-purchases', user), enabled: user?.role === 'CLIENT',
    queryFn: ({ signal }) => unwrap(api.GET(sharedPurchasesPath, { signal })),
    retry: retryPrivateQuery, gcTime: 0, refetchOnWindowFocus: 'always',
  });
  if (error) return <Card title='Комплектации по заявкам компании'>
    <ErrorPlate error={error} /><button className='sc-link' onClick={() => void refetch()}>Повторить загрузку</button>
  </Card>;
  if (!data?.length) return null;
  return <Card title='Комплектации по заявкам компании'><ul className='sc-plain-list'>
    {data.map(item => <li key={item.applicationId}><Link to={'/purchases/' + item.applicationId + '/options'}>
      Заказ {item.orderNumber}</Link></li>)}
  </ul></Card>;
}
