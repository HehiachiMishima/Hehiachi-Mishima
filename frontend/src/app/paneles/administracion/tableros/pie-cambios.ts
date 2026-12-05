import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { Button } from '../../../shared/ui/button/button';

/**
 * Pie de los diálogos con tablero: «N cambios sin guardar» + Descartar + Guardar cambios; al
 * cerrar con cambios pide confirmación en el mismo pie; sin cambios, solo «Listo». Va en el
 * hueco `modal-footer` del diálogo:
 *   <app-pie-cambios modal-footer class="modal-foot" [cambios]="n" … />
 */
@Component({
  selector: 'app-pie-cambios',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Button],
  template: `
    @if (confirmando()) {
      <span class="pie-aviso" role="alert">
        ¿Cerrar sin guardar {{ cambios() }} {{ cambios() === 1 ? 'cambio' : 'cambios' }}?
      </span>
      <button type="button" appButton variant="secondary" data-autofocus (click)="seguir.emit()">Seguir editando</button>
      <button type="button" appButton variant="danger" (click)="cerrar.emit()">Cerrar sin guardar</button>
    } @else if (cambios() > 0) {
      <span class="pie-aviso">
        {{ cambios() }} {{ cambios() === 1 ? 'cambio sin guardar' : 'cambios sin guardar' }}
      </span>
      <button type="button" appButton variant="secondary" [disabled]="guardando()" (click)="descartar.emit()">
        Descartar
      </button>
      <button type="button" appButton [loading]="guardando()" [disabled]="guardando()" (click)="guardar.emit()">
        Guardar cambios
      </button>
    } @else {
      <button type="button" appButton (click)="cerrar.emit()">Listo</button>
    }
  `,
  styles: `
    @use 'design' as d;

    .pie-aviso {
      align-self: center;
      margin-right: auto;
      @include d.type('body-01-medium');
      color: d.color('text-muted');
    }

    // Pantallas chicas: el aviso arriba de los botones, a todo el ancho.
    @include d.bp-down('sm') {
      .pie-aviso {
        flex: 1 1 100%;
        margin-right: 0;
        text-align: center;
      }
    }
  `,
})
export class PieCambios {
  readonly cambios = input(0);
  readonly guardando = input(false);
  /** Se pidió cerrar con cambios sin guardar: el pie pregunta. */
  readonly confirmando = input(false);
  readonly descartar = output<void>();
  readonly guardar = output<void>();
  readonly seguir = output<void>();
  /** «Listo» o «Cerrar sin guardar». */
  readonly cerrar = output<void>();
}
