# CoreBank 360

Laboratorio de banca digital para practicar decisiones de nivel senior: dinero consistente, concurrencia, idempotencia y seguridad. Usa datos ficticios y no es un producto para producción.

## Estado

Funciona una página web donde un cliente ve sus cuentas y transfiere, y la API REST sobre PostgreSQL que la atiende: registro de clientes, apertura de cuentas, transferencias atómicas e idempotentes, saldo, movimientos y saldo histórico. Un operador puede reversar una transferencia y conciliar los saldos con el ledger. Cada transferencia publica un evento en RabbitMQ, que se audita una sola vez. Keycloak emite los tokens y la API comprueba cada uno. Lo que sigue está en el [backlog](docs/backlog.md).

## Requisitos

- Java 25
- Node 22.22.3 o posterior, solo para la página web
- Docker en ejecución; las pruebas levantan PostgreSQL, Keycloak y RabbitMQ

## Probar

```bash
cd backend
./gradlew test
```

En Windows: `.\gradlew test`.

Para ver solo las pruebas que protegen el dinero:

```bash
./gradlew :r2dbc-postgresql:test
```

## Servicios locales

```bash
cp .env.example .env    # cambia las contraseñas
docker compose up -d
```

Crea la base de datos, aplica las migraciones, crea el usuario limitado de la API e inicia Keycloak en http://localhost:8081 y RabbitMQ, con su consola en http://localhost:15672. `docker compose down` los detiene y conserva los datos.

## Iniciar la API

Con los servicios locales en marcha, usa las contraseñas que pusiste en `.env`:

```bash
cd backend
DB_PASSWORD=tu-clave RABBIT_PASSWORD=tu-otra-clave ./gradlew :app-service:bootRun
```

En PowerShell: `$env:DB_PASSWORD="tu-clave"; $env:RABBIT_PASSWORD="tu-otra-clave"; .\gradlew :app-service:bootRun`.

Keycloak trae tres usuarios ficticios: `ana` y `luis` son clientes, y `operador` registra clientes, abre cuentas, reversa y concilia. Todos usan la contraseña `DEMO_USERS_PASSWORD`. Para pedir un token (necesita `jq`):

```bash
TOKEN=$(curl -s http://localhost:8081/realms/corebank/protocol/openid-connect/token \
  -d grant_type=password -d client_id=corebank-terminal \
  -d username=operador -d password=tu-clave-de-usuarios | jq -r .access_token)
```

Con él se puede llamar a la API:

```bash
curl -s http://localhost:8080/api/v1/reconciliation-differences -H "Authorization: Bearer $TOKEN"
```

El contrato completo está en http://localhost:8080/openapi.yaml.

## Usar la página web

Necesita Node 22.22.3 o posterior. Primero registra a los clientes ficticios y ábreles cuentas; se hace una sola vez:

```bash
node --env-file=.env demo/datos.mjs
```

Luego inicia la página y abre http://localhost:4200. Ingresa como `ana` o `luis`:

```bash
cd web
npm ci
npm start
```

Sus pruebas: `npm test` usa una API simulada. `npm run e2e` recorre la aplicación real con un navegador y revisa la accesibilidad; necesita todo en marcha, la variable `DEMO_USERS_PASSWORD` y, la primera vez, `npx playwright install chromium`.

## Ver trazas y métricas

Es opcional y descarga unos 4 GB:

```bash
docker compose --profile telemetry up -d
```

Inicia la API con `SPRING_PROFILES_ACTIVE=telemetry` y abre http://localhost:3000. Cada respuesta de error trae un `traceId`: búscalo en Tempo, dentro de Explore, o en los logs de la API.

## Dónde está cada cosa

| Carpeta | Contenido |
|---|---|
| `backend/domain/model` | Entidades, reglas y puertos |
| `backend/domain/usecase` | Casos de uso; empieza por `ExecuteTransferUseCase` |
| `backend/infrastructure/entry-points` | API REST y su contrato `openapi.yaml` |
| `backend/infrastructure/driven-adapters` | Adaptadores de salida; aquí está el SQL |
| `web` | Página web en Angular; empieza por `transfer-page.ts` |
| `demo` | Datos ficticios para la demostración |
| `ejemplos` | Junior y senior lado a lado, un archivo por episodio |
| `database/migrations` | Esquema y permisos |
| `identity` | Realm de ejemplo de Keycloak |
| `database/queries` | Datos y consultas para medir; resultados en `docs/consultas.md` |
| `load` | Prueba de carga; resultados en `docs/carga.md` |
| `docs/adr` | Decisiones grandes |
| `docs/decisiones.md` | Decisiones pequeñas, explicadas para un junior |
| `docs/sustentacion.md` | Demostración de 20 minutos y preguntas frecuentes |
| `docs/incidentes` | Fallas provocadas, con su diagnóstico y arreglo |
| `docs/diagramas` | Vistas 4+1 para draw.io |
| `docs/serie-videos.md` | Episodios y su relación con el código |

## Ramas

Git Flow: `main` tiene lo entregado, `develop` integra y cada historia usa `feature/CB-xxx-nombre`.

```bash
git switch develop
git switch -c feature/CB-010-eventos
# cambios, pruebas y commits
git switch develop
git merge --no-ff feature/CB-010-eventos
```
