import { Directive, ElementRef, OnDestroy, OnInit, inject, input, output } from '@angular/core';

export interface SoltarFichas {
  ids: readonly number[];
  /** Lado de donde salieron y lado donde se soltaron: el valor de su `data-zona`. */
  origen: string;
  destino: string;
  /** Por qué no se puede soltar ahí (null = válido). */
  motivo: string | null;
}

/**
 * Arrastrar fichas entre los lados de un tablero (permisos ↔ rol, roles ↔ usuario, permisos ↔
 * concedidos/denegados). Se escucha una sola vez en el tablero, el destino se resalta tocando
 * clases en el DOM y Angular solo se entera al soltar (`soltar`). Si la ficha tomada está
 * elegida, viaja toda la selección.
 *
 * Marcado que espera: cada ficha con `[data-ficha]="id"` y `draggable="true"`; cada lado con
 * `[data-zona]`, cuyo valor llega tal cual en `soltar`. El arrastre es la vía rápida con mouse;
 * elegir con clic (o Enter/Espacio) y usar los botones de la barra hace lo mismo en táctil y teclado.
 */
@Directive({ selector: '[appArrastreFichas]' })
export class ArrastreFichas implements OnInit, OnDestroy {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly validar = input.required<(ids: readonly number[], destino: string) => string | null>();
  readonly grupo = input<(id: number) => readonly number[]>((id) => [id]);
  /** Nombre en plural de las fichas, para la etiqueta del arrastre en grupo («3 permisos»). */
  readonly nombreGrupo = input('fichas');
  readonly soltar = output<SoltarFichas>();

  private ids: readonly number[] = [];
  private origen: string | null = null;
  private destino: string | null = null;
  private origenes: HTMLElement[] = [];
  private marcada: HTMLElement | null = null;
  private retirar: (() => void) | null = null;

  ngOnInit(): void {
    const host = this.host.nativeElement;
    const eventos: [string, (e: DragEvent) => void][] = [
      ['dragstart', (e) => this.alIniciar(e)],
      ['dragover', (e) => this.alPasar(e)],
      ['drop', (e) => this.alSoltar(e)],
      ['dragend', () => this.limpiar()],
    ];
    for (const [nombre, manejador] of eventos) {
      host.addEventListener(nombre, manejador as EventListener);
    }
    this.retirar = () => {
      for (const [nombre, manejador] of eventos) {
        host.removeEventListener(nombre, manejador as EventListener);
      }
    };
  }

  ngOnDestroy(): void {
    this.retirar?.();
    this.limpiar();
  }

  private alIniciar(evento: DragEvent): void {
    const ficha = (evento.target as HTMLElement | null)?.closest<HTMLElement>('[data-ficha]');
    const id = Number(ficha?.dataset['ficha']);
    const origen = this.zonaDe(ficha ?? null);
    if (!ficha || !id || !origen) {
      return;
    }
    const grupo = this.grupo()(id);
    this.ids = grupo.includes(id) ? grupo : [id];
    this.origen = origen;
    const host = this.host.nativeElement;
    this.origenes = this.ids.flatMap((fichaId) => {
      const elemento = host.querySelector<HTMLElement>(`[data-ficha="${fichaId}"]`);
      return elemento ? [elemento] : [];
    });
    // Chrome cancela el arrastre si el origen cambia de estilo dentro de `dragstart`.
    const origenes = this.origenes;
    requestAnimationFrame(() => {
      if (this.origen !== null) {
        for (const elemento of origenes) {
          elemento.classList.add('tp-ficha--arrastrada');
        }
        host.classList.add('tp--arrastrando');
      }
    });
    if (evento.dataTransfer) {
      evento.dataTransfer.effectAllowed = 'move';
      evento.dataTransfer.setData('text/plain', this.ids.join(','));
      if (this.ids.length > 1) {
        this.fantasma(evento.dataTransfer, this.ids.length);
      }
    }
  }

  /**
   * Etiqueta con cuántas fichas viajan. Vive en el body, fuera del componente: estilos en línea
   * con las variables del tema (consola plana: recta, mono mayúscula, acento de selección).
   */
  private fantasma(datos: DataTransfer, cantidad: number): void {
    const etiqueta = document.createElement('div');
    etiqueta.textContent = `${cantidad} ${this.nombreGrupo()}`;
    Object.assign(etiqueta.style, {
      position: 'fixed',
      top: '-200px',
      left: '0',
      padding: '4px 10px',
      background: 'var(--color-accent)',
      color: 'var(--color-on-accent)',
      font: '500 12px/1.4 "Geist Mono Variable", "Geist Mono", ui-monospace, monospace',
      letterSpacing: '0.05em',
      textTransform: 'uppercase',
      whiteSpace: 'nowrap',
    });
    document.body.appendChild(etiqueta);
    datos.setDragImage(etiqueta, 16, 16);
    setTimeout(() => etiqueta.remove());
  }

  private alPasar(evento: DragEvent): void {
    if (this.origen === null) {
      return;
    }
    const zona = (evento.target as HTMLElement | null)?.closest<HTMLElement>('[data-zona]') ?? null;
    const destino = this.zonaDe(zona);
    if (!zona || !destino) {
      return;
    }
    // Se acepta siempre para que `drop` llegue y pueda explicar un rechazo.
    evento.preventDefault();
    if (evento.dataTransfer) {
      evento.dataTransfer.dropEffect = 'move';
    }
    if (destino === this.destino) {
      return;
    }
    this.destino = destino;
    this.desmarcar();
    if (destino !== this.origen) {
      const valido = this.validar()(this.ids, destino) === null;
      zona.classList.add(valido ? 'tp-zona--destino' : 'tp-zona--prohibido');
      this.marcada = zona;
    }
  }

  private alSoltar(evento: DragEvent): void {
    const zona = (evento.target as HTMLElement | null)?.closest<HTMLElement>('[data-zona]') ?? null;
    const destino = this.zonaDe(zona);
    const origen = this.origen;
    const ids = this.ids;
    this.limpiar();
    if (!destino || !origen) {
      return;
    }
    evento.preventDefault();
    if (destino !== origen) {
      this.soltar.emit({ ids, origen, destino, motivo: this.validar()(ids, destino) });
    }
  }

  private zonaDe(elemento: HTMLElement | null): string | null {
    return elemento?.closest<HTMLElement>('[data-zona]')?.dataset['zona'] || null;
  }

  private desmarcar(): void {
    this.marcada?.classList.remove('tp-zona--destino', 'tp-zona--prohibido');
    this.marcada = null;
  }

  private limpiar(): void {
    this.desmarcar();
    for (const elemento of this.origenes) {
      elemento.classList.remove('tp-ficha--arrastrada');
    }
    this.host.nativeElement.classList.remove('tp--arrastrando');
    this.ids = [];
    this.origen = null;
    this.destino = null;
    this.origenes = [];
  }
}
