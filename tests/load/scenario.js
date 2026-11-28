import http from 'k6/http';
import { sleep, check } from 'k6';
import { Trend, Rate, Counter } from 'k6/metrics';
import { application, finalStatus } from './contract.js';

const api = __ENV.API_URL || 'http://localhost:18080';
const conveyor = new Trend('application_total_ms', true);
const completed = new Rate('application_completed');
const four = new Rate('api_4xx'), five = new Rate('api_5xx'), errors = new Rate('api_errors');
const submitted = new Counter('applications_submitted');
const started = new Counter('applications_started');
const warmup = __ENV.METRICS_WARMUP === '1';
const vus = Number(__ENV.LOAD_VUS || 5);
const pollInterval = Number(__ENV.LOAD_POLL_INTERVAL_SECONDS || 0.5);
const decisionTimeout = Number(__ENV.LOAD_DECISION_TIMEOUT_SECONDS || 100);
export const options = {
  scenarios: warmup
    ? { warmup: { executor: 'per-vu-iterations', vus: 1, iterations: Number(__ENV.LOAD_WARMUP_ITERATIONS || 3), maxDuration: '10m' } }
    : { baseline: { executor: 'constant-vus', vus, duration: __ENV.LOAD_DURATION || '30s', gracefulStop: __ENV.LOAD_GRACEFUL_STOP || '120s' } },
  thresholds: {
    checks: ['rate==1'],
    application_completed: [`rate>=${__ENV.LOAD_MIN_COMPLETION_RATE || 1}`],
    api_errors: [`rate<=${__ENV.LOAD_MAX_ERROR_RATE || 0.01}`],
    http_req_duration: [`p(95)<${__ENV.LOAD_HTTP_P95_MS || 2000}`],
    application_total_ms: [`p(95)<${__ENV.LOAD_DECISION_P95_MS || 30000}`],
  },
  summaryTrendStats: ['avg', 'min', 'max', 'med', 'p(50)', 'p(95)', 'p(99)', 'count'],
};
function req(method, path, body, token, extra = {}) {
  const result = http.request(method, api + '/api/v1' + path, body == null ? null : JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}), ...extra },
    tags: { name: `${method} ${path.replace(/[a-f0-9]{8}-[a-f0-9-]{27,}/g, ':id')}` },
    timeout: `${__ENV.LOAD_REQUEST_TIMEOUT_SECONDS || 30}s`,
  });
  four.add(result.status >= 400 && result.status < 500);
  five.add(result.status >= 500);
  errors.add(result.status === 0 || result.status >= 400);
  return result;
}
function json(response) {
  try { return response.json(); } catch { return null; }
}
function accepted(response, status, name) {
  return check(response, { [name]: value => value.status === status });
}
function journey() {
  if (!accepted(req('GET', '/products'), 200, 'products available')) return false;
  const login = req('POST', '/auth/demo-login', { login: 'demo-coffee' });
  if (!accepted(login, 200, 'login succeeds')) return false;
  const token = json(login)?.accessToken;
  if (!check(token, { 'token returned': value => typeof value === 'string' })) return false;
  const draft = req('POST', '/client/applications', {
    productCode: 'EXPRESS', amount: 1500000, termMonths: 24, purpose: 'WORKING_CAPITAL',
  }, token);
  if (!accepted(draft, 201, 'draft created')) return false;
  const created = application(json(draft));
  if (!check(created, { 'draft contract valid': value => value !== null })) return false;
  const path = `/client/applications/${created.id}`;
  const patched = req('PATCH', path, {
    bkiConsent: true, form: { finance: { annualRevenue: 9600000, netProfit: 1450000, monthlyLoanPayments: 38000 }, confirmations: { dataAccurate: true } },
  }, token, { 'If-Match': String(created.version) });
  if (!accepted(patched, 200, 'draft saved')) return false;
  const start = Date.now();
  const response = req('POST', `${path}/submit`, null, token, { 'Idempotency-Key': `load-${__VU}-${__ITER}-${Date.now()}` });
  if (!check(response, { 'application submitted': value => [200, 202].includes(value.status) })) return false;
  submitted.add(1);
  while (Date.now() - start < decisionTimeout * 1000) {
    const result = req('GET', path, null, token);
    if (!accepted(result, 200, 'status available')) return false;
    const current = application(json(result));
    if (!check(current, { 'status contract valid': value => value !== null })) return false;
    if (finalStatus(current.status)) {
      conveyor.add(Date.now() - start);
      return check(current, { 'coffee approved': value => value.status === 'APPROVED' });
    }
    sleep(pollInterval);
  }
  return false;
}
export default function () {
  started.add(1);
  completed.add(journey());
  sleep(0.2);
}
export function handleSummary(data) {
  return { [__ENV.LOAD_SUMMARY_PATH || (warmup ? '/results/warmup.json' : '/results/k6.json')]: JSON.stringify(data, null, 2),
    stdout: `${warmup ? 'Warmup' : 'Measured'} ${data.metrics.http_reqs?.values.count || 0} HTTP requests\n` };
}
