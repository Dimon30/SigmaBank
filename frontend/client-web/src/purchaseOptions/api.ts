import { useQuery } from '@tanstack/react-query';
import { unwrap, useAuth, type ApiClient } from '@smartcredit/shared';
import { identityKey, retryPrivateQuery } from '../identityKey';

const optionsPath = '/api/v1/client/applications/{id}/purchase-options';
const chatPath = '/api/v1/client/applications/{id}/purchase-options/conversation';
export const sharedPurchasesPath = '/api/v1/client/purchase-options';

const loadOptions = (api: ApiClient, id: string, signal: AbortSignal) =>
  unwrap(api.GET(optionsPath, { params: { path: { id } }, signal }));

export type OptionsView = Awaited<ReturnType<typeof loadOptions>>;
export type PurchaseOption = OptionsView['options'][number];

export function usePurchaseOptions(id: string) {
  const { api, user } = useAuth();
  const key = [...identityKey('purchase-options', user), id] as const;
  const query = useQuery({ queryKey: key, enabled: !!id && user?.role === 'CLIENT',
    queryFn: ({ signal }) => loadOptions(api, id, signal), retry: retryPrivateQuery, gcTime: 0,
    refetchOnWindowFocus: 'always' });
  return { key, query };
}

export function selectPurchase(api: ApiClient, id: string, revision: string, optionId: string, key: string) {
  return unwrap(api.POST('/api/v1/client/applications/{id}/purchase-options/selection', {
    params: { path: { id }, header: { 'Idempotency-Key': key } }, body: { revision, optionId },
  }));
}

export function useConversation(id: string) {
  const { api, user } = useAuth();
  const key = [...identityKey('purchase-conversation', user), id] as const;
  const query = useQuery({ queryKey: key, enabled: !!id && user?.role === 'CLIENT',
    queryFn: ({ signal }) => unwrap(api.GET(chatPath, { params: { path: { id } }, signal })),
    retry: retryPrivateQuery, gcTime: 0, refetchInterval: 20_000, refetchOnWindowFocus: 'always' });
  return { key, query };
}

export function sendMessage(api: ApiClient, id: string, text: string, version: number, requestId: string) {
  return unwrap(api.POST(chatPath, { params: { path: { id } }, body: { text, version, requestId } }));
}
