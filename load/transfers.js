// Mide las transferencias con dos repartos de trabajo. Cómo ejecutarlo: docs/carga.md
import http from 'k6/http';
import { check, fail } from 'k6';
import { Counter } from 'k6/metrics';

const API = __ENV.API_URL || 'http://localhost:8080';
const IDENTITY = __ENV.IDENTITY_URL || 'http://localhost:8081';
const PASSWORD = __ENV.DEMO_USERS_PASSWORD;
const SECONDS = Number(__ENV.SECONDS || 60);
const WARM_UP = 20;
const TOGETHER = Boolean(__ENV.TOGETHER); // Ambos a la vez: ¿una cuenta muy activa perjudica a las demás?
const ACCOUNTS_PER_CUSTOMER = 100;
const INITIAL_DEPOSIT = 10000000;

const completed = new Counter('completed');
const busy = new Counter('busy');
const failed = new Counter('failed');

const SCENARIOS = ['repartidas', 'una_cuenta'];

// La carga llega a un ritmo fijo, aunque la API se atrase. Con usuarios que esperan su respuesta para volver a pedir,
// una API lenta recibiría menos trabajo y el resultado se vería mejor de lo que es.
const arrivals = (exec, rate, startTime, seconds = SECONDS) => ({
  executor: 'constant-arrival-rate',
  exec,
  rate: Number(rate),
  duration: `${seconds}s`,
  startTime: `${startTime}s`,
  preAllocatedVUs: 200,
  maxVUs: 400,
  gracefulStop: '10s',
});

export const options = {
  scenarios: {
    // Java compila mientras trabaja: los primeros segundos son más lentos y no se informan.
    calentamiento: arrivals('spread', 100, 0, WARM_UP),
    repartidas: arrivals('spread', __ENV.SPREAD_RATE || 100, WARM_UP + 5),
    una_cuenta: arrivals('single', __ENV.SINGLE_RATE || 50, TOGETHER ? WARM_UP + 5 : WARM_UP + SECONDS + 15),
  },
  setupTimeout: '2m',
  teardownTimeout: '2m',
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  thresholds: Object.assign(
    { 'checks{group:::teardown}': ['rate==1'] },
    // Sin un umbral, k6 no separa los resultados de cada escenario.
    ...SCENARIOS.map((name) => ({
      [`http_req_duration{scenario:${name}}`]: ['p(99)>=0'],
      [`completed{scenario:${name}}`]: ['count>=0'],
      [`busy{scenario:${name}}`]: ['count>=0'],
      [`failed{scenario:${name}}`]: ['count==0'],
      [`dropped_iterations{scenario:${name}}`]: ['count>=0'],
    })),
  ),
};

export function setup() {
  if (!PASSWORD) fail('Define DEMO_USERS_PASSWORD con la contraseña de tu archivo .env');
  const operator = token('operador');
  const [ana, luis] = ['ana', 'luis'].map((username, index) => {
    const customer = post('/customers', operator, {
      identitySubject: `0197f000-0000-7000-8000-00000000000${index + 1}`,
      document: { type: 'CC', number: `100000${index + 1}` },
      fullName: `${username} Prueba`,
      email: `${username}@example.com`,
    });
    if (customer.status !== 201) fail(`La base de datos debe estar vacía. La API respondió: ${customer.body}`);
    const accounts = Array.from({ length: ACCOUNTS_PER_CUSTOMER }, () => {
      const account = post(`/customers/${customer.json('id')}/accounts`, operator, {
        type: 'SAVINGS', initialDeposit: `${INITIAL_DEPOSIT}.00`, currency: 'COP',
      });
      return account.status === 201 ? account.json('id') : fail(`No se pudo abrir una cuenta: ${account.body}`);
    });
    return { token: token(username), accounts };
  });
  return { ana, luis };
}

export function spread({ ana, luis }) {
  const [from, to] = Math.random() < 0.5 ? [ana, luis] : [luis, ana];
  transfer(from.token, pick(from.accounts), pick(to.accounts));
}

export function single({ ana, luis }) {
  transfer(ana.token, ana.accounts[0], pick(luis.accounts));
}

/** El dinero cambia de cuenta, pero el total es el mismo. */
export function teardown({ ana, luis }) {
  const total = [ana, luis]
    .flatMap(({ token, accounts }) => accounts.map((id) => get(`/accounts/${id}/balance`, token).json('available')))
    .reduce((sum, balance) => sum + Math.round(Number(balance) * 100), 0);
  const report = post('/reconciliations', token('operador'), {}).json();
  check(null, {
    'el total de dinero no cambió': () => total === 2 * ACCOUNTS_PER_CUSTOMER * INITIAL_DEPOSIT * 100,
    'la conciliación no encontró diferencias': () => report.ledgerBalanced && report.differences.length === 0,
  });
}

export function handleSummary({ metrics, root_group }) {
  const value = (metric, name, key) => metrics[`${metric}{scenario:${name}}`]?.values[key] ?? 0;
  const rows = SCENARIOS.map((name) => [
    name,
    (value('completed', name, 'count') / SECONDS).toFixed(1),
    ...['med', 'p(95)', 'p(99)', 'max'].map((key) => `${value('http_req_duration', name, key).toFixed(0)} ms`),
    value('busy', name, 'count'),
    value('failed', name, 'count'),
    value('dropped_iterations', name, 'count'),
  ]);
  const checks = root_group.groups.flatMap((group) => group.checks).concat(root_group.checks)
    .map(({ name, fails }) => `${fails === 0 ? 'OK   ' : 'FALLA'} ${name}`);
  const header = ['escenario', 'por segundo', 'mediana', 'p95', 'p99', 'máximo', '503', 'errores', 'sin enviar'];
  const lines = [header, header.map(() => '---'), ...rows].map((row) => `| ${row.join(' | ')} |`);
  return { stdout: `\n${lines.join('\n')}\n\n${checks.join('\n')}\n` };
}

function transfer(bearer, sourceAccountId, destinationAccountId) {
  const response = post('/transfers', bearer, { sourceAccountId, destinationAccountId, amount: '1.00', currency: 'COP' });
  // 503 es una respuesta prevista: la cuenta está muy disputada y el cliente debe volver a intentar.
  const outcome = { 201: completed, 503: busy }[response.status] || failed;
  outcome.add(1);
}

function token(username) {
  const response = http.post(`${IDENTITY}/realms/corebank/protocol/openid-connect/token`, {
    grant_type: 'password', client_id: 'corebank-terminal', username, password: PASSWORD,
  });
  return response.json('access_token') || fail(`Keycloak no entregó un token: ${response.body}`);
}

const headers = (bearer) => ({ Authorization: `Bearer ${bearer}`, 'Content-Type': 'application/json' });
const get = (path, bearer) => http.get(`${API}/api/v1${path}`, { headers: headers(bearer), tags: { name: 'consulta' } });
const post = (path, bearer, body) => http.post(`${API}/api/v1${path}`, JSON.stringify(body), {
  headers: { ...headers(bearer), 'Idempotency-Key': uuid() }, tags: { name: 'operación' },
});
const pick = (list) => list[Math.floor(Math.random() * list.length)];
const uuid = () => crypto.randomUUID();
