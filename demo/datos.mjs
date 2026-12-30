// Registra a los dos clientes ficticios y les abre cuentas con dinero.
// Uso, con los servicios y la API en marcha: node --env-file=.env demo/datos.mjs
const API = process.env.API_URL ?? "http://localhost:8080";
const IDENTITY = process.env.IDENTITY_URL ?? "http://localhost:8081";

const CUSTOMERS = [
  {
    user: 1,
    fullName: "Ana Prueba",
    accounts: [
      ["SAVINGS", "2500000.00"],
      ["CHECKING", "800000.00"],
    ],
  },
  { user: 2, fullName: "Luis Prueba", accounts: [["SAVINGS", "1000000.00"]] },
];

await ready('Keycloak', `${IDENTITY}/realms/corebank`);
await ready('la API', `${API}/actuator/health`);
const token = await operatorToken();
for (const { user, fullName, accounts } of CUSTOMERS) {
  const customer = await post("/api/v1/customers", {
    identitySubject: `0197f000-0000-7000-8000-00000000000${user}`,
    document: { type: "CC", number: `100000${user}` },
    fullName,
    email: `cliente${user}@example.com`,
  });
  if (customer.code === "CUSTOMER_ALREADY_EXISTS") {
    console.log(`${fullName} ya estaba registrado; no se cambia nada.`);
    continue;
  }
  for (const [type, initialDeposit] of accounts) {
    const account = await post(`/api/v1/customers/${customer.id}/accounts`, {
      type,
      initialDeposit,
      currency: "COP",
    });
    console.log(
      `${fullName}: cuenta ${account.number} con $ ${initialDeposit}`,
    );
  }
}

/** Recién iniciado, un servicio tarda en responder. Espera hasta dos minutos. */
async function ready(name, url) {
  for (let attempt = 0; attempt < 60; attempt++) {
    const response = await fetch(url).catch(() => null);
    if (response?.ok) {
      return;
    }
    if (attempt === 0) {
      console.log(`Esperando a ${name}…`);
    }
    await new Promise((resolve) => setTimeout(resolve, 2000));
  }
  throw new Error(`${name} no responde en ${url}. ¿Está en marcha?`);
}

async function operatorToken() {
  const response = await fetch(
    `${IDENTITY}/realms/corebank/protocol/openid-connect/token`,
    {
      method: "POST",
      body: new URLSearchParams({
        grant_type: "password",
        client_id: "corebank-terminal",
        username: "operador",
        password: process.env.DEMO_USERS_PASSWORD ?? "",
      }),
    },
  );
  if (!response.ok) {
    throw new Error(
      `Keycloak respondió ${response.status}. Revisa DEMO_USERS_PASSWORD en tu archivo .env`,
    );
  }
  return (await response.json()).access_token;
}

async function post(path, body) {
  const response = await fetch(API + path, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
      "Idempotency-Key": crypto.randomUUID(),
    },
    body: JSON.stringify(body),
  });
  const result = await response.json();
  if (!response.ok && result.code !== "CUSTOMER_ALREADY_EXISTS") {
    throw new Error(`${path} respondió ${response.status}: ${result.detail}`);
  }
  return result;
}
