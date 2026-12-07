/**
 * Simulador de la API para angular-responsive-guard (verificación sin backend).
 *
 * Responde a la app compilada (dist/frontend/browser, apiUrl '/api') con datos
 * realistas y EXTREMOS: nombres de 60+ caracteres, correos sin espacios,
 * catálogos largos y tableros con todas las zonas ocupadas (asignados, sin
 * asignar, bloqueados, inactivos, concedidos y denegados). Nada sale de la
 * máquina: no hay credenciales ni datos reales.
 */
export const origenes = ['http://app.local/api'];

const FECHA = '2026-12-01T15:04:05Z';
const ok = (datos, mensaje = 'OK') => ({ json: { exito: true, mensaje, datos, timestamp: FECHA } });

// ------------------------------------------------------------------ permisos

const BASE = [
  'DASHBOARD_ADMIN',
  'VER_USUARIOS', 'CREAR_USUARIOS', 'MODIFICAR_USUARIOS', 'ELIMINAR_USUARIOS',
  'VER_ROLES', 'CREAR_ROLES', 'MODIFICAR_ROLES', 'ELIMINAR_ROLES', 'ASIGNAR_ROLES',
  'VER_PERMISOS', 'CREAR_PERMISOS', 'MODIFICAR_PERMISOS', 'ELIMINAR_PERMISOS', 'ASIGNAR_PERMISOS',
  'VER_AUDITORIA', 'VER_MONITOREO',
];
const LARGOS = [
  'VER_REPORTES_CONSOLIDADOS_DE_AUDITORIA_HISTORICA_POR_MODULO_Y_SEDE',
  'EXPORTAR_USUARIOS_CON_HISTORIAL_COMPLETO_DE_ACCESOS_Y_SESIONES',
  'CREAR_PLANTILLAS_DE_NOTIFICACION_PARA_CAMBIOS_MASIVOS_DE_ROLES',
  'MODIFICAR_POLITICAS_DE_CONTRASENA_Y_BLOQUEO_POR_INTENTOS_FALLIDOS',
  'ELIMINAR_SESIONES_INACTIVAS_DE_DISPOSITIVOS_NO_RECONOCIDOS',
  'CONFIGURAR_INTEGRACIONES_CON_PROVEEDORES_DE_IDENTIDAD_EXTERNOS',
  'PANEL_ADMINISTRACION',
  'APROBAR_SOLICITUDES_DE_ACCESO_TEMPORAL_A_DATOS_SENSIBLES',
];
const AREAS = ['INVENTARIO', 'FACTURACION', 'ALMACENES', 'PROVEEDORES', 'COMPRAS', 'DESPACHOS'];
const VERBOS = ['VER', 'CREAR', 'MODIFICAR', 'ELIMINAR', 'EXPORTAR'];
const GENERADOS = AREAS.flatMap((a) => VERBOS.map((v) => `${v}_${a}`));

// La base limita nombres de rol, permiso y usuario a 50 caracteres (VARCHAR(50)): el extremo real.
const corto = (n) => n.slice(0, 50).replace(/_+$/, '');
const NOMBRES_PERMISO = [...BASE, ...LARGOS.map(corto), ...GENERADOS];
const NO_OTORGABLE = corto('APROBAR_SOLICITUDES_DE_ACCESO_TEMPORAL_A_DATOS_SENSIBLES');
const INACTIVOS = new Set(['ELIMINAR_DESPACHOS', 'EXPORTAR_COMPRAS']);

const PERMISOS = NOMBRES_PERMISO.map((nombre, i) => ({
  id: i + 1,
  nombre,
  descripcion: `Permite ${nombre.toLowerCase().replace(/_/g, ' ')} en todas las sedes y entornos configurados del sistema.`,
  activo: !INACTIVOS.has(nombre),
  creadoEn: FECHA, actualizadoEn: null, creadoPor: 1, actualizadoPor: null,
  protegido: i < BASE.length,
}));
const permisoPorNombre = new Map(PERMISOS.map((p) => [p.nombre, p]));

// ------------------------------------------------------------------ roles

const NOMBRES_ROL = [
  'ADMINISTRADOR',
  'SUPERVISOR_DE_OPERACIONES_LOGISTICAS_Y_INVENTARIOS',
  'AUDITOR', 'SOPORTE', 'ANALISTA_DE_DATOS', 'JEFE_DE_ALMACEN', 'OPERADOR_DE_DESPACHO',
  'COORDINADOR_DE_COMPRAS_INTERNACIONALES_Y_PROVEEDOR',
  'FACTURACION', 'MESA_DE_AYUDA', 'SEGURIDAD_INFORMATICA', 'GERENCIA_GENERAL',
  'CONTROL_DE_CALIDAD', 'RECURSOS_HUMANOS', 'TESORERIA', 'CONTABILIDAD',
  'PLANIFICACION', 'TRANSPORTE', 'ATENCION_AL_CLIENTE', 'LEGAL', 'COMERCIAL',
  'MARKETING', 'PRODUCCION', 'MANTENIMIENTO', 'INVESTIGACION', 'ARCHIVO',
  'PRACTICANTE', 'INVITADO_SOLO_LECTURA', 'INTEGRACIONES_EXTERNAS', 'BACKOFFICE',
];
const ROL_LARGO = NOMBRES_ROL[1];
const ROLES = NOMBRES_ROL.map((nombre, i) => ({
  id: i + 1,
  nombre,
  descripcion: i === 1
    ? 'Supervisa las operaciones logísticas de todas las sedes regionales, aprueba ajustes de inventario y coordina despachos urgentes con transporte.'
    : `Rol de ${nombre.toLowerCase().replace(/_/g, ' ')}.`,
  activo: nombre !== 'ARCHIVO',
  creadoEn: FECHA, actualizadoEn: null, creadoPor: 1, actualizadoPor: null,
  protegido: i === 0,
}));
/** Permisos de cada rol: el ADMINISTRADOR todos, el resto una franja del catálogo. */
const permisosDelRol = (rol) =>
  rol.id === 1 ? NOMBRES_PERMISO : NOMBRES_PERMISO.filter((_, i) => (i + rol.id) % 3 === 0);

// ------------------------------------------------------------------ usuarios

const SESION = {
  id: 1, usuario: 'zoe.sesion.pruebas', nombre: 'Zoe', apellido: 'Pruebas',
  email: 'zoe.sesion.pruebas@ejemplo.test', telefono: null, activo: true,
  creadoEn: FECHA, actualizadoEn: null, creadoPor: null, actualizadoPor: null, protegido: true,
};
const EXTREMO = {
  id: 2,
  usuario: 'alejandra.fernanda.gutierrez.villanueva.y.santiago',
  nombre: 'Alejandra María Fernanda de los Ángeles',
  apellido: 'Gutiérrez Villanueva de la Torre y Santisteban',
  email: 'alejandra.fernanda.gutierrez.villanueva.y.santiago@direccion-regional-logistica.ejemplo.test',
  telefono: '+51 999 888 777',
  activo: true, creadoEn: FECHA, actualizadoEn: null, creadoPor: 1, actualizadoPor: null, protegido: false,
};
const COMUNES = [
  ['beatriz.rojas', 'Beatriz', 'Rojas'], ['carlos.mendoza', 'Carlos', 'Mendoza'], ['diana.salas', 'Diana', 'Salas'],
  ['eduardo.paz', 'Eduardo', 'Paz'], ['fiorella.vega', 'Fiorella', 'Vega'], ['gonzalo.rios', 'Gonzalo', 'Ríos'],
  ['hilda.castro', 'Hilda', 'Castro'], ['ivan.quispe', 'Iván', 'Quispe'], ['julia.flores', 'Julia', 'Flores'],
  ['kevin.huaman', 'Kevin', 'Huamán'], ['lucia.torres', 'Lucía', 'Torres'], ['mario.chavez', 'Mario', 'Chávez'],
].map(([usuario, nombre, apellido], i) => ({
  id: i + 3, usuario, nombre, apellido, email: `${usuario}@ejemplo.test`, telefono: null,
  activo: i !== 4, creadoEn: FECHA, actualizadoEn: null, creadoPor: 1, actualizadoPor: null, protegido: false,
}));
const USUARIOS = [EXTREMO, ...COMUNES, SESION];
const rolesDeUsuario = (id) => (id === 1 ? [ROLES[0]] : ROLES.filter((r) => (r.id + id) % 4 === 0).slice(0, 6));

// ------------------------------------------------------------------ tableros

const SIN_PERMISO = (p) => `No puedes conceder ni retirar el permiso '${p}' porque no lo tienes.`;

function tableroRolesUsuario(id) {
  const usuario = USUARIOS.find((u) => u.id === id) ?? EXTREMO;
  const asignados = new Set(rolesDeUsuario(id).map((r) => r.id));
  return {
    usuarioId: usuario.id,
    usuario: usuario.usuario,
    bloqueo: null,
    roles: ROLES.map((r) => {
      const permisos = permisosDelRol(r);
      return {
        id: r.id, nombre: r.nombre, descripcion: r.descripcion, activo: r.activo, protegido: r.protegido,
        asignado: asignados.has(r.id), permisos: permisos.length, usuarios: (r.id * 37) % 1500,
        permisosActivos: permisos.filter((p) => !INACTIVOS.has(p)).slice(0, 40),
        motivoDar: r.nombre === 'INTEGRACIONES_EXTERNAS' ? SIN_PERMISO(corto('CONFIGURAR_INTEGRACIONES_CON_PROVEEDORES_DE_IDENTIDAD_EXTERNOS')) : null,
        motivoQuitar: null,
      };
    }),
  };
}

function tableroPermisosUsuario(id) {
  const usuario = USUARIOS.find((u) => u.id === id) ?? EXTREMO;
  const roles = rolesDeUsuario(id);
  return {
    usuarioId: usuario.id,
    usuario: usuario.usuario,
    bloqueo: null,
    permisos: PERMISOS.map((p, i) => {
      const deRoles = roles.filter((r) => permisosDelRol(r).includes(p.nombre)).map((r) => r.nombre);
      const excepcion = i % 11 === 0 ? true : i % 13 === 0 ? false : null;
      return {
        id: p.id, nombre: p.nombre, descripcion: p.descripcion, activo: p.activo,
        porRol: deRoles.length > 0, roles: deRoles.length ? deRoles : null, excepcion,
        otorgable: p.nombre !== NO_OTORGABLE,
      };
    }),
  };
}

function tableroPermisosRol(id) {
  const rol = ROLES.find((r) => r.id === id) ?? ROLES[1];
  const asignados = new Set(permisosDelRol(rol));
  return {
    rolId: rol.id, nombre: rol.nombre, activo: rol.activo, protegido: rol.protegido,
    usuarios: 1284, bloqueo: null,
    permisos: PERMISOS.map((p) => ({
      id: p.id, nombre: p.nombre, descripcion: p.descripcion, activo: p.activo,
      asignado: asignados.has(p.nombre), roles: (p.id * 7) % 31,
      otorgable: p.nombre !== NO_OTORGABLE,
    })),
  };
}

// ------------------------------------------------------------------ rutas

export default function responder({ metodo, ruta }) {
  const r = ruta.replace(/^\/api/, '');
  let m;

  if (r === '/auth/refresh' && metodo === 'POST') {
    // Vence en 1 h: un vencimiento lejano desborda setTimeout (> 24,8 días) y la app renovaría sin parar.
    const expiraEn = new Date(Date.now() + 3_600_000).toISOString();
    return ok({ token: 'token-de-pruebas', tipo: 'Bearer', expiraEn, usuario: SESION, permisos: BASE });
  }
  if (r === '/auth/sesion') return ok({ usuario: SESION, permisos: BASE });
  if (r === '/auth/logout') return ok(null);

  if (r === '/usuarios' && metodo === 'GET') return ok(USUARIOS);
  if (r === '/usuarios/resumen') {
    return ok(USUARIOS.map((u) => ({
      usuarioId: u.id,
      roles: rolesDeUsuario(u.id).map((x) => x.nombre),
      permisos: [...new Set(rolesDeUsuario(u.id).flatMap(permisosDelRol))],
    })));
  }
  if ((m = r.match(/^\/usuarios\/(\d+)\/roles\/tablero$/))) return ok(tableroRolesUsuario(+m[1]));
  if ((m = r.match(/^\/usuarios\/(\d+)\/roles$/)) && metodo === 'PATCH') return ok(tableroRolesUsuario(+m[1]));
  if ((m = r.match(/^\/usuarios\/(\d+)\/roles$/))) return ok(rolesDeUsuario(+m[1]));
  if ((m = r.match(/^\/usuarios\/(\d+)\/permisos\/tablero$/))) return ok(tableroPermisosUsuario(+m[1]));
  if ((m = r.match(/^\/usuarios\/(\d+)\/permisos$/)) && metodo === 'PATCH') return ok(tableroPermisosUsuario(+m[1]));
  if ((m = r.match(/^\/usuarios\/(\d+)$/))) return ok(USUARIOS.find((u) => u.id === +m[1]) ?? EXTREMO);

  if (r === '/roles' && metodo === 'GET') return ok(ROLES);
  if ((m = r.match(/^\/roles\/(\d+)\/permisos\/tablero$/))) return ok(tableroPermisosRol(+m[1]));
  if ((m = r.match(/^\/roles\/(\d+)\/permisos$/)) && metodo === 'PATCH') return ok(tableroPermisosRol(+m[1]));
  if ((m = r.match(/^\/roles\/(\d+)\/permisos$/))) {
    const rol = ROLES.find((x) => x.id === +m[1]) ?? ROLES[1];
    return ok(permisosDelRol(rol).map((n) => permisoPorNombre.get(n)));
  }
  if ((m = r.match(/^\/roles\/(\d+)\/usuarios$/))) return ok(USUARIOS.filter((u) => rolesDeUsuario(u.id).some((x) => x.id === +m[1])));
  if ((m = r.match(/^\/roles\/(\d+)$/))) return ok(ROLES.find((x) => x.id === +m[1]) ?? ROLES[1]);

  if (r === '/permisos' && metodo === 'GET') return ok(PERMISOS);
  if (r === '/admin/analitica') return ok(null);
  return undefined;
}

export { ROL_LARGO };
