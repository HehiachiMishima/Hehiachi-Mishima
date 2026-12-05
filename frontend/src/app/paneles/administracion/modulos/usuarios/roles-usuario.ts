import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { EMPTY, catchError, finalize, of, switchMap } from 'rxjs';
import { mensajeDeError } from '../../../../core/errors/error.util';
import { CambiosLote, RolesUsuarioTablero, Usuario } from '../../../../core/models';
import { Notificaciones } from '../../../../core/services/notificaciones';
import { UsuariosApi } from '../../../../core/services/usuarios.api';
import { EmptyState } from '../../../../shared/ui/empty-state/empty-state';
import { Modal } from '../../../../shared/ui/modal/modal';
import { formatearLogin } from '../../../../shared/util/formato';
import { PieCambios } from '../../tableros/pie-cambios';
import { TableroRoles } from '../../tableros/tablero-roles';

/**
 * Roles del usuario: tablero de arrastre (catálogo de roles ↔ usuario). Los cambios quedan
 * pendientes hasta «Guardar cambios», que los envía en una sola petición (todo o nada). Emite
 * `cerrar(true)` si se guardó algo.
 */
@Component({
  selector: 'app-roles-usuario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Modal, EmptyState, TableroRoles, PieCambios],
  styleUrl: '../../tableros/modal-tablero.scss',
  template: `
    <ui-modal [abierto]="!!usuario()" titulo="Roles del usuario" [subtitulo]="login()" ancho="lg" (cerrar)="cerrarModal()">
      @if (cargando()) {
        <div class="loading" role="status"><span class="ui-spinner" aria-hidden="true"></span> Cargando roles…</div>
      } @else if (error(); as mensaje) {
        <ui-empty icono="alerta" titulo="No se pudo cargar" [mensaje]="mensaje" />
      } @else if (datos(); as t) {
        @if (t.roles.length === 0) {
          <ui-empty icono="roles" titulo="Sin roles" mensaje="No hay roles creados en el sistema." />
        } @else {
          <app-tablero-roles
            class="tablero-modal"
            [roles]="t.roles"
            [nombreUsuario]="nombreUsuario()"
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
export class RolesUsuario {
  private readonly usuariosApi = inject(UsuariosApi);
  private readonly notificaciones = inject(Notificaciones);

  readonly usuario = input<Usuario | null>(null);
  readonly cerrar = output<boolean>();

  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly datos = signal<RolesUsuarioTablero | null>(null);
  readonly guardando = signal(false);
  readonly confirmarDescarte = signal(false);

  private readonly tablero = viewChild(TableroRoles);
  readonly cambios = computed(() => this.tablero()?.totalCambios() ?? 0);
  readonly nombreUsuario = computed(() => {
    const usuario = this.usuario();
    return usuario ? formatearLogin(usuario.usuario) : '';
  });
  private huboCambios = false;

  constructor() {
    // Cada usuario abierto pide su tablero; abrir otro cancela la carga anterior.
    toObservable(this.usuario)
      .pipe(
        switchMap((usuario) => {
          this.huboCambios = false;
          this.confirmarDescarte.set(false);
          this.datos.set(null);
          this.error.set(null);
          if (!usuario) {
            return EMPTY;
          }
          this.cargando.set(true);
          return this.usuariosApi.tableroRoles(usuario.id).pipe(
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

  login(): string {
    const usuario = this.usuario();
    return usuario ? `${usuario.nombre} ${usuario.apellido} · ${formatearLogin(usuario.usuario)}` : '';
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
    const usuario = this.usuario();
    const tablero = this.tablero();
    if (!usuario || !tablero || this.guardando() || tablero.totalCambios() === 0) {
      return;
    }
    const cambios = tablero.cambios();
    this.guardando.set(true);
    this.confirmarDescarte.set(false);
    this.usuariosApi
      .actualizarRoles(usuario.id, cambios)
      .pipe(finalize(() => this.guardando.set(false)))
      .subscribe({
        next: (datos) => {
          this.huboCambios = true;
          if (this.usuario()?.id === usuario.id) {
            this.datos.set(datos);
          }
          this.notificaciones.exito('Roles actualizados', resumenLote(formatearLogin(usuario.usuario), cambios));
        },
        error: (err: unknown) => this.notificaciones.errorHttp('No se pudieron guardar los roles', err),
      });
  }
}

/** «@ana · 2 agregados y 1 quitado». */
function resumenLote(destino: string, { agregar, quitar }: CambiosLote): string {
  const partes = [
    agregar.length ? `${agregar.length} ${agregar.length === 1 ? 'agregado' : 'agregados'}` : null,
    quitar.length ? `${quitar.length} ${quitar.length === 1 ? 'quitado' : 'quitados'}` : null,
  ].filter(Boolean);
  return `${destino} · ${partes.join(' y ')}`;
}
