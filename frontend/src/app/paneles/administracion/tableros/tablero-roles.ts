import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, linkedSignal, signal } from '@angular/core';
import { CambiosLote, RolTablero } from '../../../core/models';
import { Button } from '../../../shared/ui/button/button';
import { Icon } from '../../../shared/ui/icon/icon';
import { SearchField } from '../../../shared/ui/search-field/search-field';
import { ArrastreFichas, SoltarFichas } from './arrastre-fichas.directive';
import { clasificarPermiso, contieneTexto } from './ficha-permiso';

/** Lado del tablero: el catálogo (roles que el usuario no tiene) o la columna del usuario. */
export type ZonaRoles = 'catalogo' | 'usuario';

/** Módulo al que da acceso un rol (pestañas de la ficha y filtros). */
export interface ModuloRol {
  codigo: string;
  nombre: string;
}

/** Rol listo para dibujar: sus módulos y dónde queda con los cambios sin guardar. */
export interface FichaRol extends RolTablero {
  enUsuario: boolean;
  movida: boolean;
  /** Usuarios que lo tendrán al guardar. */
  usos: number;
  modulos: ModuloRol[];
  /** Los dos primeros módulos van en la ficha; el resto se cuenta («+2»). */
  visibles: ModuloRol[];
  extra: number;
  /** Por qué no puede pasar al otro lado (null = puede). */
  bloqueo: string | null;
  /** Texto completo para el título y los lectores de pantalla. */
  resumen: string;
}

export interface FiltroModulo extends ModuloRol {
  /** Roles del catálogo con ese módulo que también cumplen la búsqueda. */
  cantidad: number;
}

const VACIO: ReadonlySet<number> = new Set();

/** Módulos a los que dan acceso los permisos activos de un rol, sin repetir. */
function modulosDe(permisos: readonly string[]): ModuloRol[] {
  const vistos = new Map<string, ModuloRol>();
  for (const permiso of permisos) {
    const clase = clasificarPermiso(permiso);
    if (clase.modulo && !vistos.has(clase.modulo)) {
      vistos.set(clase.modulo, { codigo: clase.modulo, nombre: clase.nombreModulo });
    }
  }
  return [...vistos.values()].sort((a, b) => a.nombre.localeCompare(b.nombre));
}

/**
 * Tablero de roles de un usuario (presentación): el catálogo de roles en una rejilla de fichas y,
 * a la derecha, la columna del usuario. Los roles se pasan de un lado a otro arrastrando o
 * eligiéndolos y usando los botones; los cambios quedan pendientes hasta que la página los guarda
 * en lote. El buscador y los filtros por módulo atenúan lo que no coincide sin esconderlo.
 */
@Component({
  selector: 'app-tablero-roles',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ArrastreFichas, Icon, NgTemplateOutlet, SearchField, Button],
  templateUrl: './tablero-roles.html',
  styleUrls: ['./tablero.scss', './tablero-roles.scss'],
  host: { '(keydown.escape)': 'alEscape($event)' },
})
export class TableroRoles {
  readonly roles = input<readonly RolTablero[]>([]);
  /** Nombre en la cabecera de la columna del usuario. */
  readonly nombreUsuario = input('');
  /** Motivo por el que quien edita no puede cambiar nada (todo de solo lectura). */
  readonly bloqueo = input<string | null>(null);
  /** Mientras se guarda: no se mueve nada. */
  readonly guardando = input(false);

  /** Cambios sin guardar; se vacían cada vez que llega el catálogo (al abrir o tras guardar). */
  private readonly agregar = linkedSignal<readonly RolTablero[], ReadonlySet<number>>({
    source: this.roles,
    computation: () => VACIO,
  });
  private readonly quitar = linkedSignal<readonly RolTablero[], ReadonlySet<number>>({
    source: this.roles,
    computation: () => VACIO,
  });
  readonly elegidas = linkedSignal<readonly RolTablero[], ReadonlySet<number>>({
    source: this.roles,
    computation: () => VACIO,
  });
  readonly ladoElegido = linkedSignal<readonly RolTablero[], ZonaRoles | null>({
    source: this.roles,
    computation: () => null,
  });
  private ancla: number | null = null;

  readonly busqueda = signal('');
  /** Código del módulo filtrado («USU»…); null = todos. */
  readonly moduloFiltro = signal<string | null>(null);
  /** Último rechazo o confirmación (lectores de pantalla incluidos); se limpia al llegar el catálogo. */
  readonly aviso = linkedSignal<readonly RolTablero[], string | null>({
    source: this.roles,
    computation: () => null,
  });

  readonly fichas = computed<FichaRol[]>(() => {
    const agregar = this.agregar();
    const quitar = this.quitar();
    return this.roles().map((rol) => {
      const enUsuario = agregar.has(rol.id) || (rol.asignado && !quitar.has(rol.id));
      const movida = enUsuario !== rol.asignado;
      const modulos = modulosDe(rol.permisosActivos);
      const ficha = {
        ...rol,
        enUsuario,
        movida,
        usos: rol.usuarios + (movida ? (enUsuario ? 1 : -1) : 0),
        modulos,
        visibles: modulos.slice(0, 2),
        extra: Math.max(0, modulos.length - 2),
        bloqueo: this.bloqueoDe(rol, enUsuario),
      };
      return { ...ficha, resumen: describir(ficha) };
    });
  });

  private readonly porId = computed(() => new Map(this.fichas().map((f) => [f.id, f])));

  /** Ids que cumplen la búsqueda y el filtro de módulo; null sin ninguno (nada se atenúa). */
  readonly coinciden = computed<ReadonlySet<number> | null>(() => {
    const termino = this.busqueda().trim();
    const modulo = this.moduloFiltro();
    if (!termino && !modulo) {
      return null;
    }
    return new Set(this.fichas().filter((f) => this.cumple(f, termino, modulo)).map((f) => f.id));
  });

  readonly catalogo = computed(() => this.fichas().filter((f) => !f.enUsuario));
  readonly delUsuario = computed(() => this.fichas().filter((f) => f.enUsuario));

  /** Filtros: un botón por módulo que abre algún rol, con cuántos roles libres lo abren. */
  readonly filtros = computed<FiltroModulo[]>(() => {
    const termino = this.busqueda().trim();
    const modulos = new Map<string, ModuloRol>();
    for (const ficha of this.fichas()) {
      for (const modulo of ficha.modulos) {
        modulos.set(modulo.codigo, modulo);
      }
    }
    return [...modulos.values()]
      .sort((a, b) => a.nombre.localeCompare(b.nombre))
      .map((modulo) => ({
        ...modulo,
        cantidad: this.catalogo().filter((f) => this.cumple(f, termino, modulo.codigo)).length,
      }));
  });

  readonly coincidenciasCatalogo = computed(() => {
    const coinciden = this.coinciden();
    return coinciden ? this.catalogo().filter((f) => coinciden.has(f.id)).length : 0;
  });

  readonly elegiblesBusqueda = computed(() => {
    const coinciden = this.coinciden();
    return coinciden ? this.catalogo().filter((f) => coinciden.has(f.id) && f.bloqueo === null) : [];
  });

  readonly antes = computed(() => this.roles().filter((r) => r.asignado).length);
  readonly despues = computed(() => this.delUsuario().length);
  readonly inactivosDelUsuario = computed(() => this.delUsuario().filter((f) => !f.activo).length);

  readonly cambios = computed<CambiosLote>(() => ({ agregar: [...this.agregar()], quitar: [...this.quitar()] }));
  readonly totalCambios = computed(() => this.agregar().size + this.quitar().size);

  readonly validar = (ids: readonly number[], destino: string) => this.motivo(ids, destino as ZonaRoles);
  readonly grupo = (id: number): readonly number[] => (this.elegidas().has(id) ? [...this.elegidas()] : [id]);

  /** Un clic filtra por ese módulo; otro clic en el mismo quita el filtro. */
  filtrarModulo(codigo: string): void {
    this.moduloFiltro.update((actual) => (actual === codigo ? null : codigo));
  }

  /** Elige todas las coincidencias del catálogo que se pueden dar. */
  elegirCoincidencias(): void {
    const ids = this.elegiblesBusqueda().map((f) => f.id);
    this.ladoElegido.set(ids.length ? 'catalogo' : null);
    this.elegidas.set(new Set(ids));
    this.ancla = null;
    this.aviso.set(`${ids.length} ${ids.length === 1 ? 'rol elegido' : 'roles elegidos'}.`);
  }

  /**
   * Clic: alterna la ficha en la selección de su lado (elegir en el otro lado empieza de cero).
   * Mayús + clic: elige el tramo desde la última ficha tocada en el mismo lado.
   */
  alternar(ficha: FichaRol, lado: ZonaRoles, evento?: Event): void {
    if (this.soloLectura()) {
      this.aviso.set(this.bloqueo() ?? 'Espera a que terminen de guardarse los cambios.');
      return;
    }
    if (ficha.bloqueo && !this.elegidas().has(ficha.id)) {
      this.aviso.set(ficha.bloqueo);
      return;
    }
    const mismoLado = this.ladoElegido() === lado;
    const siguiente = new Set(mismoLado ? this.elegidas() : VACIO);
    const conMayus = (evento instanceof MouseEvent || evento instanceof KeyboardEvent) && evento.shiftKey;
    const tramo = conMayus && mismoLado ? this.tramo(ficha, lado) : null;
    if (tramo) {
      for (const id of tramo) {
        siguiente.add(id);
      }
    } else if (siguiente.has(ficha.id)) {
      siguiente.delete(ficha.id);
    } else {
      siguiente.add(ficha.id);
    }
    this.ancla = ficha.id;
    this.ladoElegido.set(siguiente.size ? lado : null);
    this.elegidas.set(siguiente);
    this.aviso.set(null);
  }

  /** Botones (teclado y pantallas táctiles): pasa la selección al otro lado. */
  moverElegidas(): void {
    const lado = this.ladoElegido();
    if (lado) {
      this.aplicar([...this.elegidas()], lado === 'catalogo' ? 'usuario' : 'catalogo');
    }
  }

  limpiarSeleccion(): void {
    this.elegidas.set(VACIO);
    this.ladoElegido.set(null);
    this.ancla = null;
  }

  /** Descarta todo lo que no se guardó. */
  descartar(): void {
    this.agregar.set(VACIO);
    this.quitar.set(VACIO);
    this.limpiarSeleccion();
    this.aviso.set('Cambios descartados.');
  }

  alSoltar(evento: SoltarFichas): void {
    if (evento.motivo) {
      this.aviso.set(evento.motivo);
      return;
    }
    this.aplicar(evento.ids, evento.destino as ZonaRoles);
  }

  alEscape(evento: Event): void {
    // Antes de cerrar el diálogo, Esc limpia la selección, luego la búsqueda y el filtro.
    if (this.elegidas().size) {
      this.limpiarSeleccion();
    } else if (this.busqueda() || this.moduloFiltro()) {
      this.busqueda.set('');
      this.moduloFiltro.set(null);
    } else {
      return;
    }
    evento.stopPropagation();
    evento.preventDefault();
  }

  private soloLectura(): boolean {
    return this.guardando() || this.bloqueo() !== null;
  }

  private cumple(ficha: FichaRol, termino: string, modulo: string | null): boolean {
    const modulos = ficha.modulos.flatMap((m) => [m.nombre, m.codigo]);
    return (
      (!modulo || ficha.modulos.some((m) => m.codigo === modulo)) &&
      contieneTexto([ficha.nombre, ficha.descripcion, ...modulos], termino)
    );
  }

  private aplicar(ids: readonly number[], destino: ZonaRoles): void {
    const motivo = this.motivo(ids, destino);
    if (motivo) {
      this.aviso.set(motivo);
      return;
    }
    const agregar = new Set(this.agregar());
    const quitar = new Set(this.quitar());
    let movidas = 0;
    for (const id of ids) {
      const ficha = this.porId().get(id);
      if (!ficha || ficha.enUsuario === (destino === 'usuario')) {
        continue;
      }
      movidas++;
      if (destino === 'usuario') {
        if (ficha.asignado) quitar.delete(id);
        else agregar.add(id);
      } else if (ficha.asignado) {
        quitar.add(id);
      } else {
        agregar.delete(id);
      }
    }
    this.agregar.set(agregar);
    this.quitar.set(quitar);
    this.limpiarSeleccion();
    const [uno, varios] =
      destino === 'usuario' ? ['rol al usuario', 'roles al usuario'] : ['rol fuera del usuario', 'roles fuera del usuario'];
    this.aviso.set(`${movidas} ${movidas === 1 ? uno : varios} (falta guardar).`);
  }

  /** Por qué esos roles no pueden ir a `destino`; null si pueden. */
  private motivo(ids: readonly number[], destino: ZonaRoles): string | null {
    if (this.soloLectura()) {
      return this.bloqueo() ?? 'Espera a que terminen de guardarse los cambios.';
    }
    for (const id of ids) {
      const ficha = this.porId().get(id);
      if (ficha && ficha.enUsuario !== (destino === 'usuario') && ficha.bloqueo) {
        return ficha.bloqueo;
      }
    }
    return null;
  }

  /** Por qué un rol no puede pasar al otro lado (null = puede). */
  private bloqueoDe(rol: RolTablero, enUsuario: boolean): string | null {
    if (enUsuario) {
      // Sacar uno que ya estaba puede estar prohibido (ADMINISTRADOR); uno recién puesto, no.
      return rol.asignado ? rol.motivoQuitar : null;
    }
    if (rol.asignado) {
      return null; // se sacó sin guardar: volver a ponerlo siempre se puede
    }
    if (!rol.activo) {
      return `«${rol.nombre}» está inactivo: reactívalo en Roles antes de asignarlo.`;
    }
    return rol.motivoDar;
  }

  /** Ids entre la ficha ancla y `ficha` en el mismo lado; null si no aplica. */
  private tramo(ficha: FichaRol, lado: ZonaRoles): number[] | null {
    const lista = lado === 'catalogo' ? this.catalogo() : this.delUsuario();
    const desde = lista.findIndex((f) => f.id === this.ancla);
    const hasta = lista.findIndex((f) => f.id === ficha.id);
    if (desde < 0 || hasta < 0) {
      return null;
    }
    const [a, b] = desde < hasta ? [desde, hasta] : [hasta, desde];
    return lista
      .slice(a, b + 1)
      .filter((f) => f.bloqueo === null)
      .map((f) => f.id);
  }
}

/** Texto completo de la ficha para el título y los lectores de pantalla. */
function describir(ficha: Omit<FichaRol, 'resumen'>): string {
  const partes = [
    ficha.nombre,
    ficha.descripcion || null,
    ficha.modulos.length ? `da acceso a ${ficha.modulos.map((m) => m.nombre).join(', ')}` : 'sin módulos',
    `${ficha.permisos} ${ficha.permisos === 1 ? 'permiso' : 'permisos'}`,
    ficha.activo ? `${ficha.usos} ${ficha.usos === 1 ? 'usuario' : 'usuarios'}` : 'inactivo',
    ficha.movida ? 'cambio sin guardar' : null,
    ficha.bloqueo,
  ];
  return partes.filter(Boolean).join(' · ');
}
