import { onCLS, onINP, onLCP, type Metric } from 'web-vitals';

/** Только тип экрана: без URL, параметров, идентификаторов и пользовательских данных. */
export function startTelemetry(app: 'client-web' | 'bank-web') {
  const screen = () => {
    const path = location.pathname;
    if (path.includes('login')) return 'login';
    if (path.includes('applications')) return 'applications';
    if (path.includes('products') || path.includes('catalog')) return 'products';
    return 'home';
  };
  const report = (metric: Metric) => {
    const body = JSON.stringify({ app, screen: screen(), name: metric.name, value: metric.value });
    void fetch('/api/v1/telemetry/vitals', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body, keepalive: true,
    }).catch(() => {});
  };
  // В изолированном headless-прогоне документ не становится скрытым при смене вкладки.
  // Там берём последнее наблюдение; обычная сборка отправляет финальные Web Vitals.
  const options = { reportAllChanges: import.meta.env['VITE_METRICS_REPORT_ALL'] === 'true' };
  // web-vitals использует объект options как ключ внутреннего состояния наблюдателя.
  onLCP(report, { ...options });
  onINP(report, { ...options });
  onCLS(report, { ...options });
  addEventListener('error', () => reportError(app, screen()));
  addEventListener('unhandledrejection', () => reportError(app, screen()));
}

function reportError(app: string, screen: string) {
  void fetch('/api/v1/telemetry/vitals', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, keepalive: true,
    body: JSON.stringify({ app, screen, name: 'ERROR', value: 1 }),
  }).catch(() => {});
}
