import { useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, unwrap, useAuth, type ApiClient, type SalesDraftPatch } from '@smartcredit/shared';

const portfolioKey = ['sales-portfolio'] as const;
const loadPortfolio = (api: ApiClient, signal: AbortSignal) => unwrap(api.GET('/api/v1/sales/portfolio', { signal }));
export type SalesCard = Awaited<ReturnType<typeof loadPortfolio>>[number];

export function useSalesPortfolio() {
  const { api } = useAuth();
  return useQuery({
    queryKey: portfolioKey,
    queryFn: ({ signal }) => loadPortfolio(api, signal),
    refetchInterval: 10_000,
    refetchOnWindowFocus: 'always',
  });
}

export type SalesPatch = Pick<SalesDraftPatch, 'version'> & Partial<Omit<SalesDraftPatch, 'version'>>;

export function useSalesActions(id: string) {
  const { api } = useAuth();
  const cache = useQueryClient();
  const params = { path: { id } };
  const authorized = async <T,>(request: Promise<T>) => {
    try {
      return await request;
    } catch (error) {
      if (error instanceof ApiError) {
        if (error.status === 403 || error.status === 404) {
          await cache.cancelQueries({ queryKey: portfolioKey });
          cache.setQueryData<SalesCard[]>(portfolioKey, (cards) => cards?.filter((card) => card.id !== id));
        }
        if ([403, 404, 409].includes(error.status)) void cache.invalidateQueries({ queryKey: portfolioKey });
      }
      throw error;
    }
  };
  const update = async (request: Promise<SalesCard>) => {
    const card = await authorized(request);
    await cache.cancelQueries({ queryKey: portfolioKey });
    cache.setQueryData<SalesCard[]>(portfolioKey, (cards) => cards?.map((old) => old.id === id ? card : old));
    void cache.invalidateQueries({ queryKey: portfolioKey });
    return card;
  };
  return {
    save: (patch: SalesPatch) => update(unwrap(api.PATCH('/api/v1/sales/applications/{id}/draft', {
      params, body: { amount: null, termMonths: null, purposeDescription: null, ...patch },
    }))),
    handoff: (version: number) => update(unwrap(api.POST('/api/v1/sales/applications/{id}/handoff', { params, body: { version } }))),
    propose: (text: string) => authorized(unwrap(api.POST('/api/v1/sales/applications/{id}/assistant/proposal', { params, body: { text } }))),
    status: () => authorized(unwrap(api.GET('/api/v1/sales/applications/{id}/assistant/status', { params }))),
  };
}

export function useClientGrant(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['sales-grant', id],
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/applications/{id}/sales-agent', { params: { path: { id } }, signal })),
    refetchInterval: (query) => query.state.data?.grant ? 10_000 : false,
    refetchOnWindowFocus: 'always',
  });
}
