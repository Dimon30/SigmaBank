import http from 'k6/http';
import { sleep, check } from 'k6';
import { Trend, Rate, Counter } from 'k6/metrics';

const api = __ENV.API_URL || 'http://localhost:18080';
const conveyor = new Trend('application_total_ms', true);
const completed = new Rate('application_completed');
const four = new Rate('api_4xx'), five = new Rate('api_5xx');
const submitted = new Counter('applications_submitted');
const warmup = __ENV.METRICS_WARMUP === '1';
export const options = {
  // Без thresholds: ухудшение сохраняется, запуск не блокируется.
  scenarios: warmup
    ? { warmup: { executor: 'per-vu-iterations', vus: 1, iterations: 3, maxDuration: '5m' } }
    : { baseline: { executor: 'constant-vus', vus: 5, duration: '30s', gracefulStop: '100s' } },
  summaryTrendStats: ['avg', 'min', 'max', 'med', 'p(50)', 'p(95)', 'p(99)', 'count'],
};
function req(method, path, body, token, extra = {}) {
  const result = http.request(method, api + '/api/v1' + path, body == null ? null : JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...extra },
    tags: { name: `${method} ${path.replace(/[a-f0-9]{8}-[a-f0-9-]{27,}/g, ':id')}` },
    timeout: '30s',
  });
  four.add(result.status >= 400 && result.status < 500); five.add(result.status >= 500);
  return result;
}
export default function () {
  check(req('GET', '/products'), { 'products available': r => r.status === 200 });
  const login = req('POST', '/auth/demo-login', { login: 'demo-coffee' });
  if (login.status !== 200) { completed.add(false); sleep(1); return; }
  const token = login.json('accessToken');
  const draft = req('POST', '/client/applications', {
    productCode: 'EXPRESS', amount: 1500000, termMonths: 24, purpose: 'WORKING_CAPITAL',
  }, token);
  if (draft.status !== 201) { completed.add(false); return; }
  const id = draft.json('id');
  const patched = req('PATCH', `/client/applications/${id}`, {
    bkiConsent: true, form: { finance: { annualRevenue: 9600000, netProfit: 1450000, monthlyLoanPayments: 38000 }, confirmations: { dataAccurate: true } },
  }, token, { 'If-Match': String(draft.json('version')) });
  if (patched.status !== 200) { completed.add(false); return; }
  const start = Date.now();
  const response = req('POST', `/client/applications/${id}/submit`, null, token, { 'Idempotency-Key': `perf-${__VU}-${__ITER}-${Date.now()}` });
  if (response.status !== 200 && response.status !== 202) { completed.add(false); return; }
  submitted.add(1);
  for (let i=0; i<180; i++) {
    const result = req('GET', `/client/applications/${id}`, null, token);
    if (result.status === 200 && ['APPROVED','COUNTER_OFFER','REJECTED','MANUAL_REVIEW','INFO_REQUESTED'].includes(result.json('status'))) {
      conveyor.add(Date.now()-start); completed.add(true); sleep(0.2); return;
    }
    sleep(0.5);
  }
  completed.add(false);
}
export function handleSummary(data) {
  return { [warmup ? '/results/warmup.json' : '/results/k6.json']: JSON.stringify(data, null, 2),
    stdout: `${warmup ? 'Warmup' : 'Measured'} ${data.metrics.http_reqs?.values.count || 0} HTTP requests\n` };
}
