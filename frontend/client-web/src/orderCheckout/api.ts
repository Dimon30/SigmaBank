import { useQuery } from '@tanstack/react-query';
import { ApiError, unwrap, useAuth, type ApiClient, type UserView } from '@smartcredit/shared';
import { identityKey, retryPrivateQuery } from '../identityKey';

export const salesOrdersKey = (user: UserView | null) => identityKey('sales-orders', user);
export const applicationOrderKey = (id: string) => ['application-order', id] as const;

const catalog = (api: ApiClient, signal: AbortSignal) =>
  unwrap(api.GET('/api/v1/public/shop/catalog', { signal }));
const salesOrders = (api: ApiClient, signal: AbortSignal) =>
  unwrap(api.GET('/api/v1/sales/orders', { signal }));

export type Catalog = Awaited<ReturnType<typeof catalog>>;
export type Order = Awaited<ReturnType<typeof salesOrders>>[number];
export type Selection = { sku: string; quantity: number }[];
export type Financing = { ownFundsRub: number; termMonths: number };

export function useCatalog() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['shop-catalog'], queryFn: ({ signal }) => catalog(api, signal) });
}

export function useSalesOrders(enabled = true) {
  const { api, user } = useAuth();
  return useQuery({
    queryKey: salesOrdersKey(user), enabled: enabled && user?.role === 'SALES_AGENT', retry: retryPrivateQuery,
    queryFn: ({ signal }) => salesOrders(api, signal),
    refetchInterval: 15_000, refetchOnWindowFocus: 'always',
  });
}

function orderRequest(items: Selection, requestId: string) {
  return { body: { items }, params: { header: { 'Idempotency-Key': requestId } } };
}

export function createShopOrder(api: ApiClient, items: Selection, requestId: string) {
  return unwrap(api.POST('/api/v1/public/shop/orders', orderRequest(items, requestId)));
}

export function createAgentOrder(api: ApiClient, items: Selection, requestId: string) {
  return unwrap(api.POST('/api/v1/sales/orders', orderRequest(items, requestId)));
}

export function useCheckoutPreview(token: string) {
  const { api, user } = useAuth();
  return useQuery({
    queryKey: ['checkout-preview', token],
    queryFn: async ({ signal }) => {
      const options = { body: { token }, signal };
      if (user?.role === 'CLIENT') {
        const preview = await unwrap(api.POST('/api/v1/client/referrals/preview', options));
        if (preview.order) return { ...preview, order: preview.order };
      } else {
        const preview = await unwrap(api.POST('/api/v1/public/referrals/preview', options));
        if (preview.order) return { ...preview, order: preview.order, applicationId: null };
      }
      throw new ApiError(404, 'ORDER_NOT_FOUND', 'Заказ недоступен');
    },
    retry: false, gcTime: 0, refetchOnWindowFocus: 'always',
    refetchInterval: (query) => query.state.data?.order.paymentStatus === 'AWAITING_PAYMENT' ? 30_000 : false,
  });
}

export function useApplicationOrder(id: string, enabled = true) {
  const { api } = useAuth();
  return useQuery({
    queryKey: applicationOrderKey(id), enabled: enabled && Boolean(id),
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/applications/{id}/order', { params: { path: { id } }, signal })),
    refetchInterval: (query) => query.state.data?.order?.paymentStatus === 'AWAITING_PAYMENT' ? 15_000 : false,
    refetchOnWindowFocus: 'always',
  });
}

export function useOrderQuote(amount: number, termMonths: number, enabled: boolean) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['order-calculation', amount, termMonths], enabled,
    queryFn: ({ signal }) => unwrap(api.POST('/api/v1/products/{code}/calculation', {
      params: { path: { code: 'INVESTMENT' } }, body: { amount, termMonths }, signal,
    })), staleTime: 60_000, retry: false,
  });
}

export const orderPath = (token: string) => '/orders/' + encodeURIComponent(token);
