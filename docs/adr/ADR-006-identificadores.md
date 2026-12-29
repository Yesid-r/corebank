# ADR-006: UUIDv7 hacia afuera y BIGINT en las líneas del ledger

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

Cada registro necesita un identificador. El que se elija aparece en la API, en los índices y en las llaves foráneas, así que cambiarlo después cuesta mucho.

## Explicado para un junior

Lo primero que uno haría es un número que sube: 1, 2, 3. Funciona, pero si tu transferencia es la 1.045 y mañana haces otra que es la 1.090, acabas de saber cuántas hizo el banco en un día.

La reacción común es usar un UUID aleatorio (versión 4). Oculta la cantidad, pero cada fila nueva cae en un lugar al azar del índice. Es como guardar libros nuevos en cualquier hueco de la biblioteca en vez de al final del estante: cada vez hay que ir a buscar y mover más.

UUIDv7 empieza con la hora. No permite contar y los nuevos quedan al final. Pesa 16 bytes contra 8 de un BIGINT, y eso importa solo donde hay muchísimas filas: las líneas del ledger, que nadie ve desde afuera.

## Opciones

| Opción | A favor | En contra |
|---|---|---|
| BIGINT en todo | 8 bytes; índices pequeños | La API revela cuántos registros hay |
| UUIDv4 en todo | No revela nada; Java lo genera | Inserta en desorden |
| **UUIDv7 y BIGINT interno** | El dominio crea el identificador; inserta en orden | Dos tipos; UUIDv7 revela la hora aproximada de creación |

En una [prueba de credativ con PostgreSQL 18](https://www.credativ.de/en/blog/postgresql-en/a-deeper-look-at-old-uuidv4-vs-new-uuidv7-in-postgresql-18/), insertar 50 millones de filas tardó 20,7 minutos con UUIDv4 y 1,8 con UUIDv7. Es una sola medición y no incluye BIGINT.

## Decisión

UUIDv7 para clientes, cuentas, transferencias, asientos y eventos. BIGINT solo para `ledger_entry`.

Java 25 no trae un generador de UUIDv7, así que hay uno pequeño en `UuidV7`, con sus pruebas.

## Cuidado con el orden

Java y PostgreSQL **no ordenan los UUID igual**: `UUID.compareTo` compara números con signo y PostgreSQL compara bytes sin signo. Por eso el orden de los bloqueos lo decide siempre SQL con `ORDER BY`, nunca Java.
