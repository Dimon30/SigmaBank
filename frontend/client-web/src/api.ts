import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useRef } from 'react';
import { identityKey, retryPrivateQuery } from './identityKey';
import {
  requestId,
  ApiError,
  apiFetch,
  documentView,
  downloadFile,
  fetchBlob,
  unwrap,
  uploadFile,
  useAuth,
  signingStatus,
  type ApplicationForm,
  type DocumentView,
  type PurposeCode,
  type CompanyProfileUpdate,
} from '@smartcredit/shared';

/** Статусы, в которых заявка «едет» по конвейеру без участия клиента — обновляем экран сами. */
const IN_PROGRESS = new Set(['SUBMITTED', 'CHECKING', 'ENRICHMENT', 'SCORING', 'MANUAL_REVIEW', 'OFFER_ACCEPTED', 'SIGNED']);

export function useCompany() {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['company'],
    queryFn: () => unwrap(api.GET('/api/v1/client/company')),
  });
}

export function useRefreshCompany() {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => unwrap(api.POST('/api/v1/client/company/refresh')),
    onSuccess: (data) => qc.setQueryData(['company'], data),
  });
}

export function useUpdateCompany() {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: CompanyProfileUpdate) => unwrap(api.PUT('/api/v1/client/company', { body })),
    onSuccess: (data) => {
      qc.setQueryData(['company'], data);
      void qc.invalidateQueries({ queryKey: ['applications'] });
    },
  });
}

export function usePurposes() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['purposes'], queryFn: () => unwrap(api.GET('/api/v1/products/purposes')), staleTime: Infinity });
}

export function useProducts(enabled = true) {
  const { api } = useAuth();
  return useQuery({ queryKey: ['products'], enabled, queryFn: () => unwrap(api.GET('/api/v1/products')), staleTime: Infinity });
}

export function useCreditInputOptions() {
  const { api } = useAuth();
  return useQuery({ queryKey: ['credit-input-options'], queryFn: () => unwrap(api.GET('/api/v1/products/input-options')), staleTime: Infinity });
}

export function useRecommendations() {
  const { api } = useAuth();
  return useMutation({
    mutationFn: (body: { purpose: PurposeCode; amount: number; termMonths: number }) =>
      unwrap(api.POST('/api/v1/products/recommendations', { body })),
  });
}

export function useApplications() {
  const { api, user } = useAuth();
  const { data, isLoading, error } = useQuery({
    queryKey: identityKey('applications', user),
    enabled: user?.role === 'CLIENT' && Boolean(user.companyId),
    queryFn: ({ signal }) => unwrap(api.GET('/api/v1/client/applications', { signal })),
    retry: retryPrivateQuery,
    refetchOnWindowFocus: 'always',
  });
  return { data: error ? undefined : data, isLoading, error };
}

export function useApplication(id: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['application', id],
    retry: retryPrivateQuery,
    refetchOnWindowFocus: 'always',
    queryFn: () =>
      unwrap(api.GET('/api/v1/client/applications/{id}', { params: { path: { id } } })),
    enabled: id.length > 0,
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
  const retryKey = useRef<{ fingerprint: string; key: string } | null>(null);
  return useMutation({
    mutationFn: (draft: DraftParams) => {
      const fingerprint = JSON.stringify(draft);
      if (retryKey.current?.fingerprint !== fingerprint) {
        retryKey.current = { fingerprint, key: crypto.randomUUID() };
      }
      return unwrap(api.POST('/api/v1/client/applications', { params: { header: { 'Idempotency-Key': retryKey.current.key } }, body: {
        productCode: draft.productCode ?? null,
        amount: draft.amount ?? null,
        termMonths: draft.termMonths ?? null,
        purpose: draft.purpose ?? null,
        purposeDescription: draft.purposeDescription ?? null,
      } }));
    },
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
          body: {
            productCode: patch.productCode ?? null,
            amount: patch.amount ?? null,
            clearAmount: patch.clearAmount ?? false,
            termMonths: patch.termMonths ?? null,
            purpose: patch.purpose ?? null,
            purposeDescription: patch.purposeDescription ?? null,
            form: patch.form ?? null,
            bkiConsent: patch.bkiConsent ?? null,
          },
        }),
      ),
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
      ),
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
      unwrap(api.POST('/api/v1/client/applications/{id}/cancel', { params: { path: { id } } })),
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
          params: { path: { id }, header: { 'Idempotency-Key': requestId() } },
        }),
      ),
    onSuccess: (app) => qc.setQueryData(['application', id], app),
  });
}

export function useDeclineOffer(id: string) {
  const { api } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () =>
      unwrap(api.POST('/api/v1/client/applications/{id}/offer/decline', { params: { path: { id } } })),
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
      ),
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
          params: { path: { id }, header: { 'Idempotency-Key': requestId() } },
          body: { password },
        }),
      ),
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
    mutationFn: (file: File) => uploadFile(`/client/applications/${appId}/documents`, file, token, documentView),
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
    queryFn: () => unwrap(api.GET('/api/v1/client/demo-documents')),
    staleTime: Infinity,
  });
}

export function useDownloadSampleRevenue() {
  const { token } = useAuth();
  return useMutation({
    mutationFn: () => downloadFile('/client/demo-documents/TEST_REVENUE', token, 'Тестовая выручка.pdf'),
  });
}

/** Берёт документ из бухгалтерии и сразу прикладывает его к заявке. */
export function useAttachFromAccounting(appId: string) {
  const { token } = useAuth();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ form, format }: { form: string; format: 'pdf' | 'png' }) => {
      let blob: Blob;
      try {
        blob = await fetchBlob(`/client/demo-documents/${encodeURIComponent(form)}?format=${format}`, token);
      } catch (error) {
        if (error instanceof ApiError && (error.status === 0 || error.status >= 500)) {
          throw new ApiError(error.status, 'ACCOUNTING_UNAVAILABLE', 'Бухгалтерия не отдала документ');
        }
        throw error;
      }
      if (blob.size === 0 || (blob.type && blob.type !== (format === 'png' ? 'image/png' : 'application/pdf'))) {
        throw new Error('Бухгалтерия вернула пустой файл или документ неизвестного формата');
      }
      const base = form === 'TEST_REVENUE' ? 'Тестовый файл с выручкой' : form === 'USN_DECLARATION' ? 'Декларация УСН' : 'Отчёт о финансовых результатах';
      const name = format === 'png' ? `${base} — скан.png` : `${base}.pdf`;
      return uploadFile(`/client/applications/${appId}/documents`, new File([blob], name, { type: blob.type }), token, documentView);
    },
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['application', appId] }),
  });
}

// ------------------------------------------------------------------ помощник

/** Разбор задачи, описанной своими словами: цель, сумма, срок (ИИ или ключевые слова). */
export function useParseTask() {
  const { api } = useAuth();
  return useMutation({
    mutationFn: (text: string) => unwrap(api.POST('/api/v1/client/assistant/parse', { body: { text } })),
  });
}

/** Объяснение статуса и решения простыми словами. */
export function useExplanation(id: string) {
  const { api } = useAuth();
  return useMutation({
    mutationFn: () =>
      unwrap(api.GET('/api/v1/client/applications/{id}/explanation', { params: { path: { id } } })),
  });
}

export function useSigningStatus(id: string, enabled: boolean) {
  const { token } = useAuth();
  const tokenRef = useRef(token);
  tokenRef.current = token;
  return useQuery({
    queryKey: ['signing-status', id],
    queryFn: async ({ signal }) => {
      const requestToken = token;
      const result = await apiFetch(`/client/applications/${encodeURIComponent(id)}/signing`, signingStatus, { signal }, requestToken);
      if (tokenRef.current !== requestToken) throw new ApiError(0, 'SESSION_CHANGED', 'Сессия изменилась — обновите данные');
      return result;
    },
    enabled: enabled && id.length > 0 && token !== null,
    refetchInterval: enabled ? 3000 : false,
  });
}
