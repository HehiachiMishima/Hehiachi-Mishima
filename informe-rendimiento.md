# Informe de auditoría de rendimiento — Plataforma de Control de Accesos (tableros de roles y permisos)

## 1. Contexto

| Campo | Valor |
|---|---|
| Fecha | 2026-12-04 |
| Commit | 85ce7cb + cambios sin commit de los tableros (endpoints `…/roles/tablero`, `…/permisos/tablero`, PATCH en lote; `tableros/`, `permisos-rol.ts`) |
| Entorno | Local, 6 CPU. PostgreSQL desechable en Docker con 200 000 usuarios, 300 roles, 500 permisos, 698 997 `usuarios_roles` y 12 460 `roles_permisos` (`backend/carga/datos-sinteticos.sql`). Frontend: build de producción servido sin backend, con `e2e/simulador-api.mjs` y Chromium (Playwright) |
| Backend | Spring Boot 4.1.3, Hibernate 7.4.15, HikariCP 7.0.2, driver PostgreSQL 42.7.14, JDK 25.0.5, virtual threads sí (`application.properties:55`); pool 20 (`:32`), `connection-timeout` 3 s (`:34`; prod 5 s), Tomcat 100 hilos (`:56`; prod 50) |
| Base de datos | PostgreSQL 17 (`postgres:17-alpine`, `shared_buffers` 256 MB, `pg_stat_statements` cargado); `max_connections` y PgBouncer de producción no verificables: `deploy/` no está en el repositorio |
| Frontend | Angular 22.1, builder `@angular/build:application` (esbuild), zoneless, RxJS 7.8 |
| Umbrales | LCP ≤ 2,5 s · INP ≤ 200 ms · CLS ≤ 0,1 · p95 API ≤ 200 ms · bundle inicial ≤ 500 KB · p95 acquire Hikari ≤ 10 ms · payload ≤ 100 KB |
| Fuera de alcance | Seguridad, SEO, accesibilidad, costes cloud. Módulos ajenos a los tableros (analítica, auditoría, login) |

## 2. Línea base

| Métrica | Escenario | Valor | Umbral | Fuente | Fecha |
|---|---|---|---|---|---|
| Q1 `rolesParaUsuario` (tablero de roles de un usuario) | `EXPLAIN (ANALYZE, BUFFERS)`, 300 roles, 698 997 `usuarios_roles` | 94,7 ms (≈ 83 ms en la subconsulta de conteo, 300 loops; shared hit=4 619) | parte del p95 ≤ 200 ms | `backend/carga/explain-antes.txt` §Q1 | 2026-12-04 |
| Q1 sin el conteo de usuarios por rol | Misma base y plan | 14,4 ms | parte del p95 ≤ 200 ms | EXPLAIN A1 (misma sesión de psql) | 2026-12-04 |
| Conteo agrupado `SELECT rol_id, count(*) FROM usuarios_roles GROUP BY rol_id` | Misma base | 64,8 ms | — | EXPLAIN A2 | 2026-12-04 |
| Q2 `permisosParaUsuario` (tablero de excepciones) | EXPLAIN, usuario con 3 roles | 0,67 ms | parte del p95 ≤ 200 ms | `explain-antes.txt` §Q2 | 2026-12-04 |
| Q3 `permisosParaRol` (tablero de permisos del rol) | EXPLAIN, 500 permisos | 1,96 ms | parte del p95 ≤ 200 ms | `explain-antes.txt` §Q3 | 2026-12-04 |
| Q4 `usuariosConRol` (aviso «llega a N usuarios») | EXPLAIN, rol con 100 000 usuarios | 7,2 ms | parte del p95 ≤ 200 ms | `explain-antes.txt` §Q4 | 2026-12-04 |
| Q5 `permisos_de` (recarga de la caché de autorización tras un lote) | EXPLAIN | 1,1 ms | — | `explain-antes.txt` §Q5 | 2026-12-04 |
| JSON de GET `/usuarios/{id}/roles/tablero` | 300 roles × 40 permisos activos | 353,8 kB sin comprimir · 7,1 kB gzip | 100 KB | `node inp-tablero.cjs` (bytesTablero) y `gzip -c \| wc -c` | 2026-12-04 |
| Ídem enviando códigos de módulo en lugar de nombres de permiso | Mismo tablero | 64,9 kB · 2,8 kB gzip | 100 KB | `node tam.cjs` | 2026-12-04 |
| Duración de interacción (Event Timing, proxy de INP) al mover fichas | Tablero de 300 roles, 8 movimientos, CPU 1× y 4× | máx. 48 ms (1×) · 80 ms (4×) | 200 ms | `node inp-tablero.cjs` (PerformanceObserver `event`) | 2026-12-04 |
| CLS `/admin/usuarios` (laboratorio) | 1366 × 657, Chromium, simulador con nombres de rol de 50 caracteres | 0,176 (sin fuentes web: 0,175) | 0,1 | `check_responsive.mjs --config responsive-guard.json` (salto de diseño) | 2026-12-04 |
| Bundle inicial | `npx ng build` (producción) | 366,08 kB (chunks: usuarios 119,29 kB, roles 53,81 kB) | 500 KB | «Initial total» de `ng build` | 2026-12-04 |
| p95 GET `/usuarios/{id}/roles/tablero` | k6 constant-arrival-rate 50 RPS, 30 s | Pendiente | 200 ms | `k6 run backend/carga/tableros.k6.js` (pasos abajo) | 2026-12-04 |
| p95 GET `/usuarios/{id}/permisos/tablero` y `/roles/{id}/permisos/tablero` | ídem | Pendiente | 200 ms | ídem | 2026-12-04 |
| p95 PATCH `/usuarios/{id}/roles` (20 RPS) y `/roles/{id}/permisos` (10 RPS) | ídem | Pendiente | 200 ms | ídem | 2026-12-04 |
| `hikaricp.connections.pending` y p95 `acquire` | Durante el k6 anterior | Pendiente | 0 · 10 ms | `analyze_pool_health.sh http://localhost:2099 -n 34 -i 5` | 2026-12-04 |
| Sentencias SQL por petición de tablero | `pg_stat_statements` tras el k6 | Pendiente | 1–2 | `pg_health.sql` §top (calls ÷ peticiones de k6) | 2026-12-04 |
| LCP / INP de campo | RUM p75 | Pendiente | 2,5 s · 200 ms | Desplegar `web-vitals` y leer el p75 tras 7 días | 2026-12-04 |

Las mediciones con backend real quedaron pendientes porque Docker Desktop se cerró dos veces durante la auditoría: se perdió la base de pruebas y el k6 que estaba en curso falló en el login. Para capturarlas, con Docker activo:

```bash
# 1. Base desechable con el esquema, pg_stat_statements y los datos sintéticos
cd backend
docker run -d --rm --name jus-audit-pg -e POSTGRES_PASSWORD='<contraseña local>' -e POSTGRES_DB=audit -e TZ=UTC \
  -p 127.0.0.1:5434:5432 -v "$PWD/schema.sql:/docker-entrypoint-initdb.d/1-schema.sql:ro" \
  postgres:17-alpine postgres -c shared_preload_libraries=pg_stat_statements -c pg_stat_statements.track=all \
  -c shared_buffers=256MB -c work_mem=16MB
docker exec -i jus-audit-pg psql -U postgres -d audit -v ON_ERROR_STOP=1 < carga/datos-sinteticos.sql
docker exec jus-audit-pg psql -U postgres -d audit -c "CREATE EXTENSION IF NOT EXISTS pg_stat_statements; ANALYZE;"

# 2. Backend contra esa base, con /actuator/metrics expuesto (valores de prueba, nunca los de producción)
./mvnw -q -DskipTests package
export BACKEND_PORT=2099 DB_HOST=localhost DB_PORT=5434 DB_NAME=audit DB_USER=postgres DB_PASSWORD='<contraseña local>' \
       DB_SSLMODE=disable JWT_SECRET='<secreto de pruebas>' USER_ADMIN='<admin de pruebas>' USER_PASSWORD='<contraseña de pruebas>' \
       MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,metrics   # más USER_NAME, USER_LASTNAME, USER_EMAIL… de application.properties
java -XX:+UseG1GC -Xmx1g -jar target/backend-0.0.1-SNAPSHOT.jar &

# 3. Carga + muestreo del pool + top de consultas
TOKEN=$(curl -s -X POST http://localhost:2099/api/auth/login -H 'Content-Type: application/json' \
  -d "{\"usuario\":\"$USER_ADMIN\",\"contrasena\":\"$USER_PASSWORD\"}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["datos"]["token"])')
docker exec jus-audit-pg psql -U postgres -d audit -c "SELECT pg_stat_statements_reset()"
ACTUATOR_AUTH="Bearer $TOKEN" bash <jus-stack>/scripts/analyze_pool_health.sh http://localhost:2099 -n 34 -i 5 > pool-antes.txt &
k6 run -e USUARIO="$USER_ADMIN" -e CONTRASENA="$USER_PASSWORD" --summary-export k6-antes.json carga/tableros.k6.js
docker exec -i jus-audit-pg psql -U postgres -d audit < <jus-stack>/scripts/pg_health.sql > pg-antes.txt
```

## 3. Hallazgos

| Severidad | Dominio | Evidencia | Anti-patrón | Corrección propuesta | Métrica esperada |
|---|---|---|---|---|---|
| Media | Base de datos | `TableroAccesosRepository.java:49` `(SELECT count(*) FROM usuarios_roles ur WHERE ur.rol_id = r.id)` dentro de `ROLES` (`:45`). Camino: cada apertura del tablero de roles de un usuario. EXPLAIN: 94,7 ms en total, de los cuales ≈ 83 ms son la subconsulta (300 loops sobre 698 997 filas); sin ella, 14,4 ms. El conteo es el mismo para todos los usuarios | Agregado correlacionado recalculado en cada petición: una lectura repetida e idéntica sin caché | Quitar la subconsulta de `ROLES` y leer `usuarios` de un `Map<Long, Long>` en caché Caffeine (`SELECT rol_id, count(*) FROM usuarios_roles GROUP BY rol_id`, TTL 60 s), invalidada en `UsuarioRolService.actualizarLote` y al borrar usuarios o roles | Q1 ≤ 15 ms en `EXPLAIN (ANALYZE, BUFFERS)`; el conteo agrupado (64,8 ms) se ejecuta como máximo 1 vez por minuto; p95 GET `/usuarios/{id}/roles/tablero` ≤ 50 ms a 50 RPS |
| Media | API | 353,8 kB por respuesta del tablero de roles (300 roles × 40 permisos). `UsuarioRolService.java:246` serializa `permisosActivos` (12 460 nombres, 262 kB), pero el cliente solo deriva módulos de ellos (`tablero-roles.ts:111` `modulosDe(rol.permisosActivos)`). `application.properties` no define `server.compression.*` | Payload > 100 KB con datos que el cliente no usa, servido sin compresión | En `RolTableroResponse`, enviar `modulos: string[]` calculados en el servidor y dejar `permisosActivos` solo para `motivoPoseerRol` (no se serializa). Además: `server.compression.enabled=true`, `server.compression.mime-types=application/json`, `server.compression.min-response-size=2KB`, o gzip en el proxy | ≤ 70 kB sin comprimir y ≤ 10 kB transferidos por respuesta (medido con el mismo tablero: 64,9 kB y 2,8 kB gzip) |
| Media | Frontend | CLS 0,176 en `/admin/usuarios` a 1366 × 657 (sin fuentes web: 0,175). `select#usr-filtro-rol` (`usuarios.html:36`) crece 489 px cuando llegan las opciones de rol (nombres de hasta 50 caracteres), la barra de filtros salta de línea y `div.table-card` baja 52 px a los 259 ms. Es anterior a los tableros, en la página que los abre | Control dimensionado por su contenido asíncrono, sin espacio reservado | Acotar el ancho del filtro de rol en `usuarios.scss`: `#usr-filtro-rol { inline-size: min(100%, 14rem); }` (la opción larga se ve completa en la lista desplegada) | CLS ≤ 0,1 (objetivo < 0,02) en `/admin/usuarios` con el mismo escenario de `check_responsive.mjs` |

## 4. Clasificación

| Verificación | Dominio | Estado | Motivo / siguiente paso |
|---|---|---|---|
| Conteo correlacionado de usuarios por rol | Base de datos | Aplicable | Ver hallazgo 1 |
| Tamaño del payload del tablero de roles | API | Aplicable | Ver hallazgo 2 |
| Salto de diseño en `/admin/usuarios` | Frontend | Aplicable | Ver hallazgo 3 |
| Conexiones retenidas (open-in-view, fugas, idle in transaction) | Backend | No aplicable | `spring.jpa.open-in-view=false` (`application.properties:44`); `leak-detection-threshold` 20 s (`:38`); `idle_in_transaction_session_timeout` 60 s y `statement_timeout` 15 s por conexión (`:29`) |
| `@Transactional` con I/O externo en los lotes | Backend | No aplicable | `actualizarLote` (usuario-rol, rol-permiso, excepciones) solo ejecuta SQL: bloqueo, comprobaciones y diff; la auditoría se encola en memoria |
| N+1 al armar los tableros | Backend | No aplicable | `UsuarioRolService.java:237-252` arma la respuesta en memoria a partir de una sola consulta agregada (`array_agg`); escrituras en lote con `unnest`/`= ANY(bigint[])` |
| Coherencia Tomcat ↔ Hikari ↔ `max_connections` | Backend | Pendiente | Virtual threads con pool 20: el límite real es el pool. Medir `pending` y `acquire` con `analyze_pool_health.sh` durante el k6 de la línea base; leer `max_connections` en producción (`SHOW max_connections`) |
| Planes de Q2–Q5 | Base de datos | No aplicable | 0,67–7,2 ms con índices; sin Seq Scan sobre tablas grandes |
| Esperas por lock en los lotes | Base de datos | No aplicable | `bloquearUsuario` y `bloquearRol` usan `FOR UPDATE` sobre una sola fila: solo compiten dos lotes sobre el mismo usuario o rol |
| `autorizacionCache.invalidarTodo()` tras cada lote de permisos de rol | Backend | No aplicable | `RolPermisoService.java:137`; la recarga por usuario cuesta 1,1 ms (Q5) y solo ocurre en su siguiente petición |
| p95 de los cinco endpoints | API | Pendiente | `k6 run backend/carga/tableros.k6.js` (sección 2) |
| Sentencias SQL por petición | Backend | Pendiente | `pg_stat_statements` tras el k6: calls de cada consulta ÷ peticiones del escenario |
| Compresión en el proxy de producción | Red | Pendiente | `deploy/` no está en el repo: `curl -s -o /dev/null -w '%{size_download}' -H 'Accept-Encoding: gzip' --compressed <host>/api/usuarios/<id>/roles/tablero` |
| Duración de las interacciones en los tableros | Frontend | No aplicable | Event Timing: máx. 48 ms (1×) y 80 ms (4× CPU) con 300 roles; muy por debajo de 200 ms |
| Bundle inicial | Frontend | No aplicable | 366,08 kB < 500 KB; los tableros van en chunks diferidos |
| Subscripciones, OnPush y `track` | Frontend | No aplicable | Componentes nuevos OnPush y zoneless; cargas con `toObservable` + `switchMap` + `takeUntilDestroyed`; `scan_jus_patterns.sh` sin hallazgos en el código nuevo (los `subscribe` de `roles.ts` son HTTP de un solo valor) |
| LCP e INP de campo | Observabilidad | Pendiente | No hay RUM: añadir `web-vitals` y leer el p75 tras 7 días |

## 5. Plan priorizado

| Orden | Nivel | Hallazgo | Impacto/Esfuerzo |
|---|---|---|---|
| 1 | N3 | Conteo correlacionado de usuarios por rol (hallazgo 1) | 3 / 2 → Ya |
| 2 | N4 | Payload del tablero de roles: módulos en lugar de nombres y compresión (hallazgo 2) | 3 / 2 → Ya |
| 3 | N4 | Ancho acotado del filtro de rol en `/admin/usuarios` (hallazgo 3, frontend en paralelo) | 2 / 1 → Ya |

## 6. Verificación antes/después

| Métrica | Antes | Después | Δ | Estado |
|---|---|---|---|---|
| Q1 `rolesParaUsuario` | 94,7 ms | 14,4 ms medido con la consulta propuesta; aún no aplicada al código | −85 % previsto | Pendiente |
| JSON del tablero de roles (300 roles) | 353,8 kB · 7,1 kB gzip | 64,9 kB · 2,8 kB gzip calculado con códigos de módulo; aún no aplicado | −82 % previsto | Pendiente |
| CLS `/admin/usuarios` | 0,176 | Pendiente | — | Pendiente |
| p95 GET `/usuarios/{id}/roles/tablero` a 50 RPS | Pendiente | Pendiente | — | Pendiente |

## 7. Veredicto

Los tableros nuevos están bien encaminados en lo que más pesa en un backend con un hilo por petición: no retienen conexiones (open-in-view desactivado, transacciones solo con SQL, timeouts de sentencia e inactividad), arman cada tablero con una sola consulta y guardan en lote. Las consultas Q2–Q5 tardan entre 0,7 y 7 ms sobre 200 000 usuarios. No hay nada crítico. El primer cambio es quitar el conteo correlacionado de usuarios por rol del tablero de roles: 83 de sus 94,7 ms, el mismo resultado para todos los usuarios y fácil de cachear. Después, enviar los módulos en lugar de los nombres de permiso y activar la compresión, para bajar la respuesta de 354 kB a menos de 10 kB transferidos. El salto de diseño de `/admin/usuarios` es anterior a los tableros y se corrige en paralelo con una línea de SCSS. PostgreSQL no es el cuello de botella con estos volúmenes. Falta la línea base con backend real (p95 por endpoint, `pending`/`acquire` de Hikari y sentencias por petición): no se pudo medir porque Docker se cerró dos veces. Los comandos están en la sección 2. Hasta tener esa medición, no hay que tocar el tamaño del pool ni los hilos de Tomcat.
