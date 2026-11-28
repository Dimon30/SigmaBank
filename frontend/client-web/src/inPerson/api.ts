import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { unwrap, useAuth, type InPersonDraftRequest, type UserView } from '@smartcredit/shared';
import { identityKey, retryPrivateQuery } from '../identityKey';

const agentDraftsKey = (user: UserView | null) => identityKey('in-person-drafts', user);
const possibleKey = (user: UserView | null) => identityKey('possible-applications', user);

export function useAgentDrafts(enabled = true) {
  const { api, user } = useAuth();
  return useQuery({
    queryKey: agentDraftsKey(user),
    enabled: enabled && user?.role === 'SALES_AGENT',
    retry: retryPrivateQuery,
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/sales/in-person-drafts', { signal })),
    refetchOnWindowFocus: 'always',
    refetchInterval: 15_000,
  });
}

export function useCreateAgentDraft() {
  const { api, user } = useAuth();
  const cache = useQueryClient();
  return useMutation({
    mutationFn: ({ body, key }: { body: InPersonDraftRequest; key: string }) =>
      unwrap(api.POST('/api/v1/sales/in-person-drafts', { body, params: { header: { 'Idempotency-Key': key } } })),
    onSuccess: () => void cache.invalidateQueries({ queryKey: agentDraftsKey(user), exact: true }),
  });
}

export function usePossibleApplications() {
  const { api, user } = useAuth();
  return useQuery({
    queryKey: possibleKey(user),
    enabled: user?.role === 'CLIENT' && Boolean(user.companyId),
    retry: retryPrivateQuery,
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/possible-applications', { signal })),
    refetchOnWindowFocus: 'always',
    refetchInterval: 15_000,
  });
}

export function usePossibleActions(id: string) {
  const { api, user } = useAuth();
  const cache = useQueryClient();
  const refresh = () => void cache.invalidateQueries({ queryKey: possibleKey(user), exact: true });
  const accept = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/client/possible-applications/{id}/accept', { params: { path: { id } } })),
    onSuccess: () => {
      refresh();
      void cache.invalidateQueries({ queryKey: identityKey('applications', user), exact: true });
    },
  });
  const decline = useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/client/possible-applications/{id}/decline', { params: { path: { id } } })),
    onSuccess: refresh,
  });
  return { accept, decline };
}
