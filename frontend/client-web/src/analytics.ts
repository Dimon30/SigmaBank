/** События пути клиента без персональных данных, текста заявки и реквизитов. Ошибка сбора не блокирует сценарий. */
export function trackProductEvent(token: string | null, type: string, applicationId?: string, step?: string) {
  if (!token) return;
  const path = applicationId
    ? `/api/v1/client/analytics/applications/${applicationId}/events`
    : '/api/v1/client/analytics/events';
  void fetch(path, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ type, step }),
  }).catch(() => undefined);
}
