import { DatePipe } from '@angular/common';
import { Component, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Bank, explain, Movement } from './bank';
import { PesosPipe } from './money';

const NAMES: Record<`${Movement['type']}_${Movement['direction']}`, string> = {
  OPENING_IN: 'Depósito inicial',
  OPENING_OUT: 'Depósito inicial',
  TRANSFER_IN: 'Transferencia recibida',
  TRANSFER_OUT: 'Transferencia enviada',
  REVERSAL_IN: 'Devolución recibida',
  REVERSAL_OUT: 'Devolución descontada',
  ADJUSTMENT_IN: 'Ajuste a favor',
  ADJUSTMENT_OUT: 'Ajuste en contra',
};

@Component({
  imports: [DatePipe, PesosPipe, RouterLink],
  template: `
    <p><a routerLink="/">Volver a tus cuentas</a></p>
    <h1>Movimientos</h1>
    @if (movements().length) {
      <table>
        <thead>
          <tr>
            <th scope="col">Movimiento</th>
            <th scope="col" class="amount">Importe</th>
          </tr>
        </thead>
        <tbody>
          @for (movement of movements(); track movement.id) {
            <tr>
              <td>
                {{ name(movement) }}
                <time [attr.datetime]="movement.effectiveAt">{{
                  movement.effectiveAt | date: 'd MMM y, h:mm a'
                }}</time>
              </td>
              <td class="amount" [class.in]="movement.direction === 'IN'">
                {{ movement.direction === 'IN' ? '+' : '−' }} {{ movement.amount | pesos }}
              </td>
            </tr>
          }
        </tbody>
      </table>
    }
    @if (problem(); as message) {
      <p role="alert" class="problem">{{ message }}</p>
    }
    <p role="status">
      {{
        loading() ? 'Consultando movimientos…' : empty() ? 'Esta cuenta no tiene movimientos.' : ''
      }}
    </p>
    @if (!loading() && (problem() || next())) {
      <button type="button" (click)="load()">
        {{ problem() ? 'Intentar de nuevo' : 'Ver más antiguos' }}
      </button>
    }
  `,
})
export class AccountPage {
  /** Llega de la dirección: /cuentas/:id */
  readonly id = input.required<string>();

  private readonly bank = inject(Bank);
  protected readonly movements = signal<Movement[]>([]);
  protected readonly next = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly problem = signal('');

  constructor() {
    effect(() => {
      this.id();
      this.movements.set([]);
      this.next.set(null);
      this.load();
    });
  }

  protected name({ type, direction }: Movement): string {
    return NAMES[`${type}_${direction}`];
  }

  protected empty(): boolean {
    return !this.problem() && this.movements().length === 0;
  }

  protected load(): void {
    this.loading.set(true);
    this.problem.set('');
    this.bank.movements(this.id(), this.next()).subscribe({
      next: (page) => {
        this.movements.update((shown) => [...shown, ...page.movements]);
        this.next.set(page.nextCursor);
        this.loading.set(false);
      },
      error: (error) => {
        this.problem.set(explain(error));
        this.loading.set(false);
      },
    });
  }
}
