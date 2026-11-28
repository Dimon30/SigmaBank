import { useQuery } from '@tanstack/react-query';
import { unwrap, useAuth, type ApiClient } from '@smartcredit/shared';

export const referralsKey = ['sales-referrals'] as const;
const portfolio = (api: ApiClient, signal: AbortSignal) => unwrap(api.GET('/api/v1/sales/referrals', { signal }));
export type ReferralPortfolio = Awaited<ReturnType<typeof portfolio>>;
export type Referral = ReferralPortfolio['items'][number];

export function useReferrals() {
  const { api } = useAuth();
  return useQuery({
    queryKey: referralsKey,
    queryFn: ({ signal }) => portfolio(api, signal),
    refetchOnWindowFocus: 'always',
    refetchInterval: 15_000,
  });
}

export function useInvitation(token: string) {
  const { api } = useAuth();
  return useQuery({
    queryKey: ['referral-preview', token],
    queryFn: ({ signal }) => unwrap(api.POST('/api/v1/client/referrals/preview', { body: { token }, signal })),
    refetchOnWindowFocus: 'always',
    retry: false,
    gcTime: 0,
  });
}
