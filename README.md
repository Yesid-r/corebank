# CoreBank 360

Laboratorio de banca digital para practicar decisiones de nivel senior: dinero consistente, concurrencia, idempotencia y seguridad. Usa datos ficticios y no es un producto para producción.

## Estado

Funciona el núcleo sobre PostgreSQL, comprobado con pruebas: registro de clientes, apertura de cuentas y transferencias atómicas e idempotentes. Todavía no hay API HTTP, así que la aplicación aún no recibe solicitudes. Lo que sigue está en el [backlog](docs/backlog.md).

## Requisitos

- Java 25
- Docker en ejecución; las pruebas levantan un PostgreSQL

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

## Base de datos local

```bash
cp .env.example .env    # cambia las contraseñas
docker compose up -d
```

Crea la base de datos, aplica las migraciones y crea el usuario limitado de la API. `docker compose down` la detiene y conserva los datos.

## Dónde está cada cosa

| Carpeta | Contenido |
|---|---|
| `backend/domain/model` | Entidades, reglas y puertos |
| `backend/domain/usecase` | Casos de uso; empieza por `ExecuteTransferUseCase` |
| `backend/infrastructure` | Adaptadores; aquí está el SQL |
| `database/migrations` | Esquema y permisos |
| `docs/adr` | Decisiones grandes |
| `docs/decisiones.md` | Decisiones pequeñas, explicadas para un junior |
| `docs/diagramas` | Vistas 4+1 para draw.io |
| `docs/serie-videos.md` | Episodios y su relación con el código |

## Ramas

Git Flow: `main` tiene lo entregado, `develop` integra y cada historia usa `feature/CB-xxx-nombre`.

```bash
git switch develop
git switch -c feature/CB-006-api
# cambios, pruebas y commits
git switch develop
git merge --no-ff feature/CB-006-api
```
