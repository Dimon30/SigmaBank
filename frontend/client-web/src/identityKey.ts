import { ApiError, type UserView } from '@smartcredit/shared';

export function identityKey(resource: string, user: UserView | null) {
  return [resource, user?.role ?? null, user?.id ?? null, user?.companyId ?? null] as const;
}

export function retryPrivateQuery(failures: number, error: Error) {
  if (error instanceof ApiError && [401, 403, 404].includes(error.status)) return false;
  return failures < 1;
}
