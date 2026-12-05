import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { EMPTY, catchError, finalize, of, switchMap } from 'rxjs';
import { mensajeDeError } from '../../../../core/errors/error.util';
import { CambiosLote, PermisosRolTablero, Rol } from '../../../../core/models';
import { Notificaciones } from '../../../../core/services/notificaciones';
import { RolesApi } from '../../../../core/services/roles.api';
import { EmptyState } from '../../../../shared/ui/empty-state/empty-state';
import { Modal } from '../../../../shared/ui/modal/modal';
import { Notice } from '../../../../shared/ui/notice/notice';
import { PieCambios } from '../../tableros/pie-cambios';
import { TableroPermisos } from '../../tableros/tablero-permisos';

/**
 * Permisos del rol: tablero de arrastre (catálogo por acción ↔ rol). Los cambios quedan
 * pendientes hasta «Guardar cambios», que los envía en una sola petición (todo o nada) y
 * afecta a todos los usuarios con el rol.
 */
@Component({
  selector: 'app-permisos-rol',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Modal, EmptyState, Notice, TableroPermisos, PieCambios],
  styleUrl: '../../tableros/modal-tablero.scss',
  template: `
    <ui-modal [abierto]="!!rol()" titulo="Permisos del rol" [subtitulo]="rol()?.nombre ?? ''" ancho="xl" (cerrar)="cerrarModal()">
      @if (cargando()) {
        <div class="loading" role="status"><span class="ui-spinner" aria-hidden="true"></span> Cargando permisos…</div>
      } @else if (error(); as mensaje) {
        <ui-empty icono="alerta" titulo="No se pudo cargar" [mensaje]="mensaje" />
      } @else if (datos(); as t) {
        @if (t.permisos.length === 0) {
          <ui-empty icono="permisos" titulo="Sin permisos" mensaje="No hay permisos en el catálogo." />
        } @else {
          @if (cambios() > 0) {
            <app-notice silent>
              Al guardar, el cambio llega a
              <strong>{{ t.usuarios }} {{ t.usuarios === 1 ? 'usuario' : 'usuarios' }}</strong> con este rol.
            </app-notice>
          }
          <app-tablero-permisos
            class="tablero-modal"
            [permisos]="t.permisos"
            [nombreRol]="t.nombre"
            [protegido]="t.protegido"
            [bloqueo]="t.bloqueo"
            [guardando]="guardando()"
          />
        }
      }
      <app-pie-cambios
        modal-footer
        class="modal-foot"
        [cambios]="cambios()"
        [guardando]="guardando()"
        [confirmando]="confirmarDescarte()"
        (descartar)="descartar()"
        (guardar)="guardar()"
        (seguir)="confirmarDescarte.set(false)"
        (cerrar)="cerrarModal(true)"
      />
    </ui-modal>
  `,
})
export class PermisosRol {
  private readonly rolesApi = inject(RolesApi);
  private readonly notificaciones = inject(Notificaciones);

  readonly rol = input<Rol | null>(null);
  readonly cerrar = output<boolean>();

  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly datos = signal<PermisosRolTablero | null>(null);
  readonly guardando = signal(false);
  readonly confirmarDescarte = signal(false);

  private readonly tablero = viewChild(TableroPermisos);
  readonly cambios = computed(() => this.tablero()?.totalCambios() ?? 0);
  private huboCambios = false;

  constructor() {
    // Cada rol abierto pide su tablero; abrir otro cancela la carga anterior.
    toObservable(this.rol)
      .pipe(
        switchMap((rol) => {
          this.huboCambios = false;
          this.confirmarDescarte.set(false);
          this.datos.set(null);
          this.error.set(null);
          if (!rol) {
            return EMPTY;
          }
          this.cargando.set(true);
          return this.rolesApi.tableroPermisos(rol.id).pipe(
            catchError((err: unknown) => {
              this.error.set(mensajeDeError(err));
              return of(null);
            }),
            finalize(() => this.cargando.set(false)),
          );
        }),
        takeUntilDestroyed(),
      )
      .subscribe((datos) => datos && this.datos.set(datos));
  }

  /** Cerrar con cambios sin guardar pide confirmación en el pie. */
  cerrarModal(forzar = false): void {
    if (this.guardando()) {
      return;
    }
    if (!forzar && this.cambios() > 0 && !this.confirmarDescarte()) {
      this.confirmarDescarte.set(true);
      return;
    }
    this.confirmarDescarte.set(false);
    this.cerrar.emit(this.huboCambios);
  }

  descartar(): void {
    this.tablero()?.descartar();
    this.confirmarDescarte.set(false);
  }

  /** Guarda en una sola petición todo lo movido en el tablero. */
  guardar(): void {
    const rol = this.rol();
    const tablero = this.tablero();
    if (!rol || !tablero || this.guardando() || tablero.totalCambios() === 0) {
      return;
    }
    const cambios = tablero.cambios();
    this.guardando.set(true);
    this.confirmarDescarte.set(false);
    this.rolesApi
      .actualizarPermisos(rol.id, cambios)
      .pipe(finalize(() => this.guardando.set(false)))
      .subscribe({
        next: (datos) => {
          this.huboCambios = true;
          if (this.rol()?.id === rol.id) {
            this.datos.set(datos);
          }
          this.notificaciones.exito('Permisos del rol actualizados', resumenLote(rol.nombre, cambios));
        },
        error: (err: unknown) => this.notificaciones.errorHttp('No se pudieron guardar los permisos', err),
      });
  }
}

/** «SUPERVISOR · 3 agregados y 1 quitado». */
function resumenLote(rol: string, { agregar, quitar }: CambiosLote): string {
  const partes = [
    agregar.length ? `${agregar.length} ${agregar.length === 1 ? 'agregado' : 'agregados'}` : null,
    quitar.length ? `${quitar.length} ${quitar.length === 1 ? 'quitado' : 'quitados'}` : null,
  ].filter(Boolean);
  return `${rol} · ${partes.join(' y ')}`;
}
