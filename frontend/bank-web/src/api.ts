import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  requestId,
  downloadFile,
  fetchBlob,
  unwrap,
  useAuth,
  type DocumentView,
  type Dossier,
  type QueueGroup,
} from '@smartcredit/shared';

export function useQueue(group: QueueGroup | null, mine: boolean, q: string, page = 0) {
  const { api } = useAuth();
  const safePage = Number.isSafeInteger(page) && page >= 0 && page <= 10_000 ? page : 0;
  return useQuery({
    queryKey: ['bank', 'queue', group, mine, q.slice(0, 200), safePage],
    placeholderData: keepPreviousData,
    // Остаток SLA вычисляет сервер; перечитываем его снимок раз в минуту.
    refetchInterval: 60_000,
    queryFn: () =>
      unwrap(
        api.GET('/api/v1/bank/applications', {
          params: { query: { ...(group ? { group } : {}), mine, ...(q ? { q: q.slice(0, 200) } : {}), page: safePage, size: 100 } },
        }),
      ),
  });
}

export function useDossier(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'dossier', id],
    queryFn: () => unwrap(api.GET('/api/v1/bank/applications/{id}', { params: { path: { id } } })),
    enabled: id.length > 0,
  });
}

function useDossierMutation<T>(id: string, fn: (vars: T) => Promise<Dossier>) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSuccess: (d) => {
      qc.setQueryData(['bank', 'dossier', id], d);
      void qc.invalidateQueries({ queryKey: ['bank', 'queue'] });
    },
  });
}

export function useAssign(id: string) {
  const { api } = useAuth();
  return useDossierMutation<void>(id, () =>
    unwrap(api.POST('/api/v1/bank/applications/{id}/assign', { params: { path: { id } } })),
  );
}

export interface DecisionInput {
  outcome: 'APPROVED' | 'COUNTER_OFFER' | 'REJECTED';
  amount: number | null;
  termMonths: number | null;
  rate: number | null;
  clientMessage: string;
  comment: string | null;
}

export function useDecide(id: string) {
  const { api } = useAuth();
  return useDossierMutation<DecisionInput>(id, (body) =>
    unwrap(
      api.POST('/api/v1/bank/applications/{id}/decision', {
        params: { path: { id }, header: { 'Idempotency-Key': requestId() } },
        body,
      }),
    ),
  );
}

export function useRequestInfo(id: string) {
  const { api } = useAuth();
  return useDossierMutation<{ question: string; requiredDocuments: string[] }>(id, (body) =>
    unwrap(api.POST('/api/v1/bank/applications/{id}/info-request', { params: { path: { id } }, body })),
  );
}

export function useDownloadDocument(appId: string) {
  const { token } = useAuth();
  return useMutation({
    mutationFn: (doc: DocumentView) => downloadFile(`/bank/applications/${appId}/documents/${doc.id}/file`, token, doc.fileName),
  });
}

export function useDashboard(days: number) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'dashboard', days],
    queryFn: () => unwrap(api.GET('/api/v1/bank/dashboard', { params: { query: { days } } })),
  });
}

export function useRegistrationRequests() {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'registration-requests'],
    refetchInterval: 15_000,
    gcTime: 0,
    queryFn: () => unwrap(api.GET('/api/v1/bank/registration-requests')),
  });
}

export function useRegistrationPassport(id: string, page: 2 | 3, enabled: boolean) {
  const { token } = useAuth();
  return useQuery({
    queryKey: ['bank', 'registration-passport', id, page],
    enabled: enabled && Boolean(id),
    gcTime: 0,
    queryFn: () => fetchBlob(`/bank/registration-requests/${id}/passport/${page}`, token),
  });
}

export function useRegistrationDecision() {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, approved, rejectionMessage }: { id: string; approved: boolean; rejectionMessage?: string }) =>
      unwrap(api.POST('/api/v1/bank/registration-requests/{id}/decision', {
        params: { path: { id } }, body: { approved, ...(rejectionMessage ? { rejectionMessage } : {}) },
      })),
    onSuccess: (_result, input) => {
      qc.removeQueries({ queryKey: ['bank', 'registration-passport', input.id] });
      void qc.invalidateQueries({ queryKey: ['bank', 'registration-requests'] });
    },
  });
}

/** Саммари досье: ИИ по фактам или шаблон. Пересчитывается после новых событий по заявке. */
export function useSummary(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'summary', id],
    queryFn: () => unwrap(api.GET('/api/v1/bank/applications/{id}/summary', { params: { path: { id } } })),
    staleTime: 30_000,
    enabled: id.length > 0,
  });
}
