import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { EMPTY, catchError, finalize, of, switchMap } from 'rxjs';
import { mensajeDeError } from '../../../../core/errors/error.util';
import { CambiosAjustes, PermisosUsuarioTablero, Usuario } from '../../../../core/models';
import { Notificaciones } from '../../../../core/services/notificaciones';
import { UsuariosApi } from '../../../../core/services/usuarios.api';
import { EmptyState } from '../../../../shared/ui/empty-state/empty-state';
import { Modal } from '../../../../shared/ui/modal/modal';
import { formatearLogin } from '../../../../shared/util/formato';
import { PieCambios } from '../../tableros/pie-cambios';
import { TableroExcepciones } from '../../tableros/tablero-excepciones';

/**
 * Permisos individuales del usuario: tablero de arrastre (lo que hereda de sus roles ↔
 * concedidos / denegados). El servidor dice qué puede tocar quien mira; los cambios se guardan
 * en una sola petición (todo o nada). Emite `cerrar(true)` si se guardó algo.
 */
@Component({
  selector: 'app-permisos-usuario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Modal, EmptyState, TableroExcepciones, PieCambios],
  styleUrl: '../../tableros/modal-tablero.scss',
  templateUrl: './permisos-usuario.html',
})
export class PermisosUsuario {
  private readonly usuariosApi = inject(UsuariosApi);
  private readonly notificaciones = inject(Notificaciones);

  readonly usuario = input<Usuario | null>(null);
  readonly cerrar = output<boolean>();

  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly datos = signal<PermisosUsuarioTablero | null>(null);
  readonly guardando = signal(false);
  readonly confirmarDescarte = signal(false);

  private readonly tablero = viewChild(TableroExcepciones);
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
          return this.usuariosApi.tableroPermisos(usuario.id).pipe(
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
      .actualizarPermisos(usuario.id, cambios)
      .pipe(finalize(() => this.guardando.set(false)))
      .subscribe({
        next: (datos) => {
          this.huboCambios = true;
          if (this.usuario()?.id === usuario.id) {
            this.datos.set(datos);
          }
          this.notificaciones.exito('Permisos individuales actualizados', resumenLote(formatearLogin(usuario.usuario), cambios));
        },
        error: (err: unknown) => this.notificaciones.errorHttp('No se pudieron guardar los permisos', err),
      });
  }
}

/** «@ana · 2 concedidos, 1 denegado y 1 devuelto a su rol». */
function resumenLote(destino: string, { conceder, denegar, heredar }: CambiosAjustes): string {
  const partes = [
    conceder.length ? `${conceder.length} ${conceder.length === 1 ? 'concedido' : 'concedidos'}` : null,
    denegar.length ? `${denegar.length} ${denegar.length === 1 ? 'denegado' : 'denegados'}` : null,
    heredar.length ? `${heredar.length} ${heredar.length === 1 ? 'devuelto a su rol' : 'devueltos a su rol'}` : null,
  ].filter((p): p is string => p !== null);
  const ultimo = partes.pop();
  return `${destino} · ${partes.length ? `${partes.join(', ')} y ${ultimo}` : ultimo}`;
}
