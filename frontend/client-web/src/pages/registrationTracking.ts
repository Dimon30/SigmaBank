const trackingKey = 'sc-registration-tracking';

type Submission = { id: string; accessToken: string };

export function registrationDestinations(successPath: unknown) {
  if (typeof successPath === 'string') {
    const order = /^\/orders\/([A-Za-z0-9_-]+)\?mode=credit$/.exec(successPath);
    if (order) {
      const path = '/orders/' + order[1] + '?mode=credit';
      return { success: path, login: path + '&step=login', retry: path + '&step=register' };
    }
    const referral = /^\/referral\/([A-Za-z0-9_-]+)$/.exec(successPath);
    if (referral) {
      const path = '/referral/' + referral[1];
      return { success: path, login: path + '?step=login', retry: path + '?step=register' };
    }
  }
  return { success: '/', login: '/login', retry: '/register' };
}

export function saveTracking(submission: Submission, successPath: string) {
  sessionStorage.setItem(trackingKey, JSON.stringify({ ...submission, successPath }));
}

export function readTracking(legacyLoginPath: string | null) {
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(trackingKey) ?? 'null');
    if (!value || typeof value !== 'object') return null;
    const row = value as Record<string, unknown>;
    if (typeof row['id'] !== 'string' || typeof row['accessToken'] !== 'string') return null;
    // Older submissions kept the login link in the pending page URL.
    const legacyPath = legacyLoginPath?.replace(/[?&]step=login$/, '');
    return { id: row['id'], accessToken: row['accessToken'], destinations: registrationDestinations(row['successPath'] ?? legacyPath) };
  } catch {
    return null;
  }
}
