import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, unwrap, useAuth, type ApiClient } from '@smartcredit/shared';

export function findRegistrationCompany(api: ApiClient, inn: string, signal: AbortSignal) {
  return unwrap(api.GET('/api/v1/auth/registration/company', { params: { query: { inn } }, signal }));
}

export function findSalesCompany(api: ApiClient, inn: string, signal: AbortSignal, refreshRepresentative?: boolean) {
  const query = refreshRepresentative ? { inn, refreshRepresentative } : { inn };
  return unwrap(api.GET('/api/v1/sales/company-lookup', { params: { query }, signal }));
}

export type SalesCompany = Awaited<ReturnType<typeof findSalesCompany>>;

export type CompanyLookupState<T> =
  | { status: 'idle' }
  | { status: 'loading'; inn: string }
  | { status: 'found'; inn: string; company: T }
  | { status: 'error'; inn: string; error: ApiError };

type CompanyFinder<T> = (api: ApiClient, inn: string, signal: AbortSignal, refreshRepresentative?: boolean) => Promise<T>;

export function useCompanyLookup<T extends { inn: string }>(find: CompanyFinder<T>) {
  const { api } = useAuth();
  const pending = useRef<AbortController | null>(null);
  const [state, setState] = useState<CompanyLookupState<T>>({ status: 'idle' });

  useEffect(() => () => pending.current?.abort(), [api]);

  const reset = useCallback(() => {
    pending.current?.abort();
    setState({ status: 'idle' });
  }, []);

  const search = useCallback(async (inn: string, refreshRepresentative?: boolean): Promise<T | null> => {
    pending.current?.abort();
    const request = new AbortController();
    pending.current = request;
    setState({ status: 'loading', inn });
    try {
      const company = await find(api, inn, request.signal, refreshRepresentative);
      if (request.signal.aborted) return null;
      if (company.inn !== inn) throw new ApiError(502, 'INVALID_RESPONSE', 'Реестр вернул сведения для другого ИНН');
      setState({ status: 'found', inn, company });
      return company;
    } catch (cause) {
      if (request.signal.aborted) return null;
      const error = cause instanceof ApiError ? cause : new ApiError(0, 'LOOKUP_FAILED', 'Не удалось проверить ИНН');
      setState({ status: 'error', inn, error });
      return null;
    }
  }, [api, find]);

  return { state, search, reset };
}
