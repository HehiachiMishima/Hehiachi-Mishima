import { PANELES } from '../../registro';

/** Columna del tablero: qué permite hacer el permiso (Acceso + CRUD + Exportar). */
export type Accion = 'P' | 'C' | 'R' | 'U' | 'D' | 'E' | 'O';

export interface ColumnaCrud {
  accion: Accion;
  titulo: string;
}

export const COLUMNAS_CRUD: readonly ColumnaCrud[] = [
  { accion: 'P', titulo: 'Acceso' },
  { accion: 'C', titulo: 'Crear' },
  { accion: 'R', titulo: 'Leer' },
  { accion: 'U', titulo: 'Actualizar' },
  { accion: 'D', titulo: 'Eliminar' },
  { accion: 'E', titulo: 'Exportar' },
  { accion: 'O', titulo: 'Otros' },
];

export const TITULO_ACCION: ReadonlyMap<Accion, string> = new Map(COLUMNAS_CRUD.map((c) => [c.accion, c.titulo]));

/** Cómo se dibuja un permiso en su ficha. */
export interface FichaPermiso {
  accion: Accion;
  /** Código corto del módulo que abre o maneja («USU», «ROL»); vacío si no es de uno registrado. */
  modulo: string;
  nombreModulo: string;
  /** Lo que el permiso abre o maneja, en mayúsculas y con tildes («AUDITORÍA»). */
  etiqueta: string;
}

/** Verbo inicial del nombre → columna. ASIGNAR y CONFIGURAR cambian algo: van con Actualizar. */
const VERBOS: ReadonlyMap<string, Accion> = new Map([
  ['PANEL', 'P'],
  ['CREAR', 'C'],
  ['VER', 'R'],
  ['MODIFICAR', 'U'],
  ['ASIGNAR', 'U'],
  ['CONFIGURAR', 'U'],
  ['ELIMINAR', 'D'],
  ['EXPORTAR', 'E'],
]);
/** Verbos que no se leen en la columna y por eso quedan en la etiqueta («ASIGNAR ROLES»). */
const VERBOS_EN_ETIQUETA = new Set(['ASIGNAR', 'CONFIGURAR']);

const TILDES: Readonly<Record<string, string>> = {
  AUDITORIA: 'AUDITORÍA',
  CONFIGURACION: 'CONFIGURACIÓN',
  ADMIN: 'ADMINISTRACIÓN',
};

const sinTildes = (texto: string) => texto.normalize('NFD').replace(/[̀-ͯ]/g, '');

interface ModuloConocido {
  codigo: string;
  nombre: string;
  /** Permiso del módulo y su objeto sin el verbo («VER_USUARIOS» → «USUARIOS»). */
  permiso: string;
  objeto: string;
}

/**
 * Módulos del registro de paneles: un permiso pertenece al módulo cuyo permiso maneja el mismo
 * objeto (CREAR_ROLES → Roles). Sale del registro, así un módulo nuevo aparece solo.
 */
const MODULOS: readonly ModuloConocido[] = PANELES.flatMap((panel) =>
  panel.modulos.map((modulo) => {
    const palabras = modulo.permiso.split('_');
    return {
      codigo: sinTildes(modulo.nombre).slice(0, 3).toUpperCase(),
      nombre: modulo.nombre,
      permiso: modulo.permiso,
      objeto: VERBOS.has(palabras[0]) ? palabras.slice(1).join('_') : modulo.permiso,
    };
  }),
);

const conTildes = (palabras: readonly string[]) => palabras.map((p) => TILDES[p] ?? p).join(' ');

/**
 * Clasifica un permiso por su nombre: «CREAR_ROLES» → Crear · ROL · ROLES. Los nombres que no
 * siguen la convención (VERBO_OBJETO) van a «Otros» con el nombre completo como etiqueta.
 */
export function clasificarPermiso(nombre: string): FichaPermiso {
  const palabras = nombre.toUpperCase().split('_').filter(Boolean);
  const verbo = VERBOS.get(palabras[0]);
  // «DASHBOARD_ADMIN» se lee como «VER_DASHBOARD».
  const tablero = !verbo && palabras[0] === 'DASHBOARD';
  const accion: Accion = verbo ?? (tablero ? 'R' : 'O');
  const resto = verbo ? palabras.slice(1) : palabras;
  const objeto = resto.join('_');
  const modulo =
    MODULOS.find((m) => m.permiso === nombre.toUpperCase()) ?? MODULOS.find((m) => m.objeto === objeto);
  const etiqueta = tablero
    ? ['DASHBOARD']
    : verbo && VERBOS_EN_ETIQUETA.has(palabras[0])
      ? [palabras[0], ...resto]
      : resto;
  return {
    accion,
    modulo: modulo?.codigo ?? '',
    nombreModulo: modulo?.nombre ?? '',
    etiqueta: conTildes(etiqueta.length ? etiqueta : palabras),
  };
}

/** Busca sin distinguir mayúsculas ni tildes en cualquiera de los textos. */
export function contieneTexto(textos: readonly (string | null | undefined)[], termino: string): boolean {
  const buscado = sinTildes(termino).toLowerCase().trim();
  return !buscado || textos.some((t) => !!t && sinTildes(t).toLowerCase().includes(buscado));
}
