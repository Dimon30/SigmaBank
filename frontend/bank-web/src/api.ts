import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  downloadFile,
  unwrap,
  useAuth,
  type DashboardData,
  type DocumentView,
  type DossierSummary,
  type Dossier,
  type QueueGroup,
  type QueueResponse,
} from '@smartcredit/shared';

export function useQueue(group: QueueGroup | null, mine: boolean, q: string, page = 0) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'queue', group, mine, q, page],
    placeholderData: keepPreviousData,
    // Остаток SLA вычисляет сервер; перечитываем его снимок раз в минуту.
    refetchInterval: 60_000,
    queryFn: () =>
      unwrap(
        api.GET('/api/v1/bank/applications', {
          params: { query: { group: group ?? undefined, mine, q: q || undefined, page, size: 100 } },
        }),
      ) as Promise<QueueResponse>,
  });
}

export function useDossier(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'dossier', id],
    queryFn: () => unwrap(api.GET('/api/v1/bank/applications/{id}', { params: { path: { id } } })) as Promise<Dossier>,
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
    unwrap(api.POST('/api/v1/bank/applications/{id}/assign', { params: { path: { id } } })) as Promise<Dossier>,
  );
}

export interface DecisionInput {
  outcome: 'APPROVED' | 'COUNTER_OFFER' | 'REJECTED';
  amount?: number;
  termMonths?: number;
  rate?: number;
  clientMessage: string;
  comment?: string;
}

export function useDecide(id: string) {
  const { api } = useAuth();
  return useDossierMutation<DecisionInput>(id, (body) =>
    unwrap(
      api.POST('/api/v1/bank/applications/{id}/decision', {
        params: { path: { id }, header: { 'Idempotency-Key': crypto.randomUUID() } },
        body: body as never,
      }),
    ) as Promise<Dossier>,
  );
}

export function useRequestInfo(id: string) {
  const { api } = useAuth();
  return useDossierMutation<{ question: string; requiredDocuments: string[] }>(id, (body) =>
    unwrap(api.POST('/api/v1/bank/applications/{id}/info-request', { params: { path: { id } }, body })) as Promise<Dossier>,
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
    queryFn: () => unwrap(api.GET('/api/v1/bank/dashboard', { params: { query: { days } } })) as Promise<DashboardData>,
  });
}

/** Саммари досье: ИИ по фактам или шаблон. Пересчитывается после новых событий по заявке. */
export function useSummary(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['bank', 'summary', id],
    queryFn: () => unwrap(api.GET('/api/v1/bank/applications/{id}/summary', { params: { path: { id } } })) as Promise<DossierSummary>,
    staleTime: 30_000,
  });
}
