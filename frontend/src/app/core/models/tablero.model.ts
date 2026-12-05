/**
 * Tableros de accesos (arrastrar y guardar en lote). El servidor ya dice, para quien mira, qué
 * puede mover: `bloqueo` (todo el tablero) y `motivoDar`/`motivoQuitar`/`otorgable` (cada ficha),
 * con las mismas reglas anti-escalada con que valida el guardado.
 */

/** Rol en el tablero de roles de un usuario. */
export interface RolTablero {
  id: number;
  nombre: string;
  descripcion: string | null;
  activo: boolean;
  /** ADMINISTRADOR. */
  protegido: boolean;
  /** Ya lo tiene el usuario (guardado). */
  asignado: boolean;
  permisos: number;
  /** Usuarios que lo tienen hoy. */
  usuarios: number;
  /** Nombres de sus permisos activos: a qué módulos da acceso. */
  permisosActivos: string[];
  /** Por qué quien mira no puede dárselo (null = puede). */
  motivoDar: string | null;
  /** Por qué quien mira no puede quitárselo si ya lo tiene (null = puede). */
  motivoQuitar: string | null;
}

export interface RolesUsuarioTablero {
  usuarioId: number;
  usuario: string;
  /** Por qué no se puede cambiar ningún rol (null = editable). */
  bloqueo: string | null;
  roles: RolTablero[];
}

/** Permiso en el tablero de ajustes individuales de un usuario. */
export interface PermisoDelUsuario {
  id: number;
  nombre: string;
  descripcion: string | null;
  activo: boolean;
  /** Algún rol activo del usuario lo da. */
  porRol: boolean;
  /** Roles activos que lo dan (null = ninguno). */
  roles: string[] | null;
  /** Ajuste individual: true concede, false deniega, null hereda. */
  excepcion: boolean | null;
  /** Quien mira puede cambiar su ajuste (tiene el permiso). */
  otorgable: boolean;
}

export interface PermisosUsuarioTablero {
  usuarioId: number;
  usuario: string;
  bloqueo: string | null;
  permisos: PermisoDelUsuario[];
}

/** Permiso en el tablero de permisos de un rol. */
export interface PermisoDelRol {
  id: number;
  nombre: string;
  descripcion: string | null;
  activo: boolean;
  /** Ya está en el rol (guardado). */
  asignado: boolean;
  /** En cuántos roles está. */
  roles: number;
  /** Quien mira puede moverlo (tiene el permiso). */
  otorgable: boolean;
}

export interface PermisosRolTablero {
  rolId: number;
  nombre: string;
  activo: boolean;
  /** ADMINISTRADOR: solo recibe permisos. */
  protegido: boolean;
  /** Usuarios a los que afecta guardar. */
  usuarios: number;
  bloqueo: string | null;
  permisos: PermisoDelRol[];
}

/** Lote de roles de un usuario o de permisos de un rol. */
export interface CambiosLote {
  agregar: number[];
  quitar: number[];
}

/** Lote de ajustes individuales. */
export interface CambiosAjustes {
  conceder: number[];
  denegar: number[];
  heredar: number[];
}
