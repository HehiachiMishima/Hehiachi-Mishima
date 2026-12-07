// Línea base de los tableros de accesos a RPS constante (k6 constant-arrival-rate).
// Datos: 200 000 usuarios, 300 roles, 500 permisos, ~700 000 usuarios_roles (jus-audit-pg).
import http from 'k6/http';
import { check } from 'k6';
import { Trend } from 'k6/metrics';

const BASE = __ENV.BASE || 'http://localhost:2099/api';
const RPS = Number(__ENV.RPS || 50);
const DUR = __ENV.DUR || '30s';
const bytes = new Trend('bytes_respuesta');

const escenario = (exec, inicio, rps = RPS) => ({
  executor: 'constant-arrival-rate', exec, rate: rps, timeUnit: '1s', duration: DUR,
  preAllocatedVUs: 50, maxVUs: 400, startTime: inicio, tags: { esc: exec },
});

export const options = {
  scenarios: {
    roles_usuario: escenario('rolesUsuario', '0s'),
    permisos_usuario: escenario('permisosUsuario', '35s'),
    permisos_rol: escenario('permisosRol', '70s'),
    lote_roles: escenario('loteRoles', '105s', 20),
    lote_permisos_rol: escenario('lotePermisosRol', '140s', 10),
  },
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)', 'max', 'count'],
  thresholds: {
    'http_req_duration{esc:rolesUsuario}': ['p(95)<200'],
    'http_req_duration{esc:permisosUsuario}': ['p(95)<200'],
    'http_req_duration{esc:permisosRol}': ['p(95)<200'],
    'http_req_duration{esc:loteRoles}': ['p(95)<200'],
    'http_req_duration{esc:lotePermisosRol}': ['p(95)<200'],
    'bytes_respuesta{esc:rolesUsuario}': ['p(50)>0'],
    'bytes_respuesta{esc:permisosUsuario}': ['p(50)>0'],
    'bytes_respuesta{esc:permisosRol}': ['p(50)>0'],
    'http_req_failed{esc:rolesUsuario}': ['rate<0.01'],
    'http_req_failed{esc:permisosUsuario}': ['rate<0.01'],
    'http_req_failed{esc:permisosRol}': ['rate<0.01'],
    'http_req_failed{esc:loteRoles}': ['rate<0.01'],
    'http_req_failed{esc:lotePermisosRol}': ['rate<0.01'],
  },
};

export function setup() {
  const r = http.post(`${BASE}/auth/login`, JSON.stringify({ usuario: __ENV.USUARIO, contrasena: __ENV.CONTRASENA }),
    { headers: { 'Content-Type': 'application/json' } });
  check(r, { login: (x) => x.status === 200 });
  return { token: r.json('datos.token') };
}

const azar = (min, max) => min + Math.floor(Math.random() * (max - min + 1));
const cab = (t) => ({ headers: { Authorization: `Bearer ${t}`, 'Content-Type': 'application/json' } });

function medir(r, esc) {
  check(r, { [`${esc} 200`]: (x) => x.status === 200 });
  bytes.add(r.body ? r.body.length : 0, { esc });
}

export function rolesUsuario(d) {
  medir(http.get(`${BASE}/usuarios/${azar(1000, 200000)}/roles/tablero`, cab(d.token)), 'rolesUsuario');
}
export function permisosUsuario(d) {
  medir(http.get(`${BASE}/usuarios/${azar(1000, 200000)}/permisos/tablero`, cab(d.token)), 'permisosUsuario');
}
export function permisosRol(d) {
  medir(http.get(`${BASE}/roles/${azar(3, 300)}/permisos/tablero`, cab(d.token)), 'permisosRol');
}
export function loteRoles(d) {
  const u = azar(1000, 200000);
  const r = http.patch(`${BASE}/usuarios/${u}/roles`, JSON.stringify({ agregar: [azar(3, 300)], quitar: [] }), cab(d.token));
  check(r, { 'loteRoles 200': (x) => x.status === 200 });
}
export function lotePermisosRol(d) {
  const r = http.patch(`${BASE}/roles/${azar(3, 300)}/permisos`, JSON.stringify({ agregar: [azar(19, 500)], quitar: [] }), cab(d.token));
  check(r, { 'lotePermisosRol 200': (x) => x.status === 200 });
}
