import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  API_BASE,
  downloadFile,
  unwrap,
  uploadFile,
  useAuth,
  type ApplicationForm,
  type ApplicationSummary,
  type ApplicationView,
  type CompanyView,
  type DemoDocument,
  type DocumentView,
  type Explanation,
  type ParsedTask,
  type PurposeCode,
  type RecommendationResponse,
} from '@smartcredit/shared';

/** Статусы, в которых заявка «едет» по конвейеру без участия клиента — обновляем экран сами. */
const IN_PROGRESS = new Set(['SUBMITTED', 'CHECKING', 'ENRICHMENT', 'SCORING', 'MANUAL_REVIEW', 'OFFER_ACCEPTED', 'SIGNED']);

export function useCompany() {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['company'],
    queryFn: () => unwrap(api.GET('/api/v1/client/company')) as Promise<CompanyView>,
  });
}

export function useRefreshCompany() {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/client/company/refresh')) as Promise<CompanyView>,
    onSuccess: (data) => qc.setQueryData(['company'], data),
  });
}

export function usePurposes() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['purposes'], queryFn: () => unwrap(api.GET('/api/v1/products/purposes')), staleTime: Infinity });
}

export function useProducts() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['products'], queryFn: () => unwrap(api.GET('/api/v1/products')), staleTime: Infinity });
}

export function useCreditInputOptions() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['credit-input-options'], queryFn: () => unwrap(api.GET('/api/v1/products/input-options')), staleTime: Infinity });
}

export function useRecommendations() {
  const { api } = useAuth();
  return useMutation({
    mutationFn: (body: { purpose: PurposeCode; amount: number; termMonths: number }) =>
      unwrap(api.POST('/api/v1/products/recommendations', { body })) as Promise<RecommendationResponse>,
  });
}

export function useApplications() {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['applications'],
    queryFn: () => unwrap(api.GET('/api/v1/client/applications')) as Promise<ApplicationSummary[]>,
  });
}

export function useApplication(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['application', id],
    queryFn: () =>
      unwrap(api.GET('/api/v1/client/applications/{id}', { params: { path: { id } } })) as Promise<ApplicationView>,
    // Основной канал обновлений — SSE; опрос раз в 10 с — страховка на случай обрыва потока
    refetchInterval: (query) => (query.state.data && (IN_PROGRESS.has(query.state.data.status) || query.state.data.documents.some(d => ['UPLOADED','PROCESSING'].includes(d.status)) || query.state.data.offer?.presentation.canAccept) ? 10_000 : false),
  });
}

export interface DraftParams {
  productCode?: string;
  amount?: number;
  termMonths?: number;
  purpose?: PurposeCode;
  purposeDescription?: string;
}

export function useCreateDraft() {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: DraftParams) =>
      unwrap(api.POST('/api/v1/client/applications', { body: body as never })) as Promise<ApplicationView>,
    onSuccess: (app) => {
      qc.setQueryData(['application', app.id], app);
      void qc.invalidateQueries({ queryKey: ['applications'] });
    },
  });
}

export interface DraftPatch extends DraftParams {
  clearAmount?: boolean;
  form?: ApplicationForm;
  bkiConsent?: boolean;
}

/** Сохранение черновика: версия из последнего ответа сервера (оптимистичная блокировка). */
export function useSaveDraft(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ version, patch }: { version: number; patch: DraftPatch }) =>
      unwrap(
        api.PATCH('/api/v1/client/applications/{id}', {
          keepalive: true,
          params: { path: { id }, header: { 'If-Match': String(version) } },
          body: patch as never,
        }),
      ) as Promise<ApplicationView>,
    onSuccess: (app) => {
      qc.setQueryData(['application', id], app);
      void qc.invalidateQueries({ queryKey: ['applications'] });
    },
  });
}

export function useSubmit(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ idempotencyKey, version }: { idempotencyKey: string; version: number }) =>
      unwrap(
        api.POST('/api/v1/client/applications/{id}/submit', {
          params: { path: { id }, header: { 'Idempotency-Key': idempotencyKey, 'If-Match': String(version) } },
        }),
      ) as Promise<ApplicationView>,
    onSuccess: (app) => {
      qc.setQueryData(['application', id], app);
      void qc.invalidateQueries({ queryKey: ['applications'] });
    },
  });
}

export function useCancel(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(api.POST('/api/v1/client/applications/{id}/cancel', { params: { path: { id } } })) as Promise<ApplicationView>,
    onSuccess: (app) => {
      qc.setQueryData(['application', id], app);
      void qc.invalidateQueries({ queryKey: ['applications'] });
    },
  });
}

export function useAcceptOffer(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(
        api.POST('/api/v1/client/applications/{id}/offer/accept', {
          params: { path: { id }, header: { 'Idempotency-Key': crypto.randomUUID() } },
        }),
      ) as Promise<ApplicationView>,
    onSuccess: (app) => qc.setQueryData(['application', id], app),
  });
}

export function useDeclineOffer(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(api.POST('/api/v1/client/applications/{id}/offer/decline', { params: { path: { id } } })) as Promise<ApplicationView>,
    onSuccess: (app) => qc.setQueryData(['application', id], app),
  });
}

export function useAnswerInfo(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (answer: string) =>
      unwrap(
        api.POST('/api/v1/client/applications/{id}/info-response', { params: { path: { id } }, body: { answer } }),
      ) as Promise<ApplicationView>,
    onSuccess: (app) => qc.setQueryData(['application', id], app),
  });
}

export function useSign(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (password: string) =>
      unwrap(
        api.POST('/api/v1/client/applications/{id}/sign', {
          params: { path: { id }, header: { 'Idempotency-Key': crypto.randomUUID() } },
          body: { password },
        }),
      ) as Promise<ApplicationView>,
    onSuccess: async (app) => {
      qc.setQueryData(['application', id], app);
      await qc.invalidateQueries({ queryKey: ['signing-status', id] });
    },
  });
}

// ------------------------------------------------------------------ документы

/** Загрузка документа: сервер сразу распознаёт его и сверяет с заявкой. */
export function useUploadDocument(appId: string) {
  const { token } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (file: File) => uploadFile<DocumentView>(`/client/applications/${appId}/documents`, file, token),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['application', appId] }),
  });
}

export function useDeleteDocument(appId: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (documentId: string) =>
      unwrap(api.DELETE('/api/v1/client/applications/{id}/documents/{documentId}', { params: { path: { id: appId, documentId } } })),
    onSettled: () => qc.invalidateQueries({ queryKey: ['application', appId] }),
  });
}

export function useDownloadDocument(appId: string) {
  const { token } = useAuth();
  return useMutation({
    mutationFn: (doc: DocumentView) => downloadFile(`/client/applications/${appId}/documents/${doc.id}/file`, token, doc.fileName),
  });
}

/** Документы из бухгалтерии клиента — чтобы приложить файл, не выходя из кабинета. */
export function useAccountingDocuments() {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['accounting-documents'],
    queryFn: () => unwrap(api.GET('/api/v1/client/demo-documents')) as Promise<DemoDocument[]>,
    staleTime: Infinity,
  });
}

/** Берёт документ из бухгалтерии и сразу прикладывает его к заявке. */
export function useAttachFromAccounting(appId: string) {
  const { token } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ form, format }: { form: string; format: 'pdf' | 'png' }) => {
      const response = await fetch(`${API_BASE}/client/demo-documents/${form}?format=${format}`, {
        headers: token ? { Authorization: `Bearer ${token}` } : {},
      });
      if (!response.ok) throw new Error('Бухгалтерия не отдала документ');
      const blob = await response.blob();
      const base = form === 'USN_DECLARATION' ? 'Декларация УСН' : 'Отчёт о финансовых результатах';
      const name = format === 'png' ? `${base} — скан.png` : `${base}.pdf`;
      return uploadFile<DocumentView>(`/client/applications/${appId}/documents`, new File([blob], name, { type: blob.type }), token);
    },
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['application', appId] }),
  });
}

// ------------------------------------------------------------------ помощник

/** Разбор задачи, описанной своими словами: цель, сумма, срок (ИИ или ключевые слова). */
export function useParseTask() {
  const { api } = useAuth();
  return useMutation({
    mutationFn: (text: string) => unwrap(api.POST('/api/v1/client/assistant/parse', { body: { text } })) as Promise<ParsedTask>,
  });
}

/** Объяснение статуса и решения простыми словами. */
export function useExplanation(id: string) {
  const { api } = useAuth();
  return useMutation({
    mutationFn: () =>
      unwrap(api.GET('/api/v1/client/applications/{id}/explanation', { params: { path: { id } } })) as Promise<Explanation>,
  });
}

export function useSigningStatus(id: string, enabled: boolean) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['signing-status', id],
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/applications/{id}/signing', { params: { path: { id } }, signal })),
    enabled,
    refetchInterval: enabled ? 3000 : false,
  });
}
