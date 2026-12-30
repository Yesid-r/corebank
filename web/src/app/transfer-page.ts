import { Component, computed, ElementRef, inject, signal, viewChild } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Bank, explain, isUncertain, TransferOrder } from './bank';
import { parseAmount, PesosPipe } from './money';

interface Review {
  order: TransferOrder;
  recipient: string;
  number: string;
  /** Nace al revisar y no cambia en los reintentos: por eso un doble clic no transfiere dos veces. */
  key: string;
}

@Component({
  imports: [FormsModule, PesosPipe, RouterLink],
  template: `
    <h1 #title tabindex="-1">{{ heading() }}</h1>

    @if (done(); as review) {
      <p role="status">
        Enviaste {{ review.order.amount | pesos }} a {{ review.recipient }}, cuenta
        {{ review.number }}.
      </p>
      <p><a [routerLink]="['/cuentas', review.order.sourceAccountId]">Ver los movimientos</a></p>
      <button type="button" (click)="restart()">Hacer otra transferencia</button>
    } @else if (review(); as review) {
      <dl>
        <dt>Importe</dt>
        <dd>{{ review.order.amount | pesos }}</dd>
        <dt>Para</dt>
        <dd>{{ review.recipient }}, cuenta {{ review.number }}</dd>
      </dl>
      @if (problem(); as message) {
        <p role="alert" class="problem">{{ message }}</p>
      }
      <div class="actions">
        <button type="button" (click)="send(review)" [attr.aria-disabled]="busy()">
          {{ busy() ? 'Enviando…' : uncertain() ? 'Comprobar de nuevo' : 'Transferir' }}
        </button>
        @if (!uncertain()) {
          <button type="button" class="quiet" (click)="edit()" [attr.aria-disabled]="busy()">
            Corregir
          </button>
        }
      </div>
    } @else if (accounts.error(); as error) {
      <p role="alert" class="problem">{{ explain(error) }}</p>
      <button type="button" (click)="accounts.reload()">Intentar de nuevo</button>
    } @else {
      <form (ngSubmit)="check()" novalidate>
        <label for="origen">Desde</label>
        <select id="origen" name="origen" [(ngModel)]="source" required>
          @for (account of usable(); track account.id) {
            <option [value]="account.id">
              {{ account.number }} · {{ account.available | pesos }}
            </option>
          }
        </select>

        <label for="destino">Número de cuenta de destino</label>
        <input
          id="destino"
          name="destino"
          [(ngModel)]="number"
          inputmode="numeric"
          autocomplete="off"
          aria-describedby="problema"
        />

        <label for="importe">Importe en pesos</label>
        <input
          id="importe"
          name="importe"
          [(ngModel)]="amount"
          inputmode="decimal"
          autocomplete="off"
          aria-describedby="ayuda-importe problema"
        />
        <p id="ayuda-importe" class="hint">Por ejemplo: 50.000 o 50.000,50</p>

        <p id="problema" role="alert" class="problem">{{ problem() }}</p>
        <button type="submit" [attr.aria-disabled]="busy()">
          {{ busy() ? 'Buscando la cuenta…' : 'Revisar' }}
        </button>
      </form>
    }
  `,
})
export class TransferPage {
  private readonly bank = inject(Bank);
  private readonly title = viewChild.required<ElementRef<HTMLElement>>('title');

  protected readonly accounts = rxResource({ stream: () => this.bank.accounts() });
  protected readonly usable = computed(() =>
    (this.accounts.hasValue() ? this.accounts.value() : []).filter(
      ({ status }) => status === 'ACTIVE',
    ),
  );
  private readonly chosen = signal('');
  protected readonly number = signal('');
  protected readonly amount = signal('');

  protected readonly review = signal<Review | null>(null);
  protected readonly done = signal<Review | null>(null);
  protected readonly busy = signal(false);
  protected readonly uncertain = signal(false);
  protected readonly problem = signal('');
  protected readonly explain = explain;
  protected readonly heading = computed(() =>
    this.done() ? 'Transferencia hecha' : this.review() ? 'Revisa antes de enviar' : 'Transferir',
  );

  protected get source(): string {
    return this.chosen() || (this.usable()[0]?.id ?? '');
  }

  protected set source(id: string) {
    this.chosen.set(id);
  }

  protected check(): void {
    const amount = parseAmount(this.amount());
    const account = this.usable().find(({ id }) => id === this.source);
    const number = this.number().replace(/\s/g, '');
    if (this.busy()) {
      return;
    }
    if (!account) {
      return this.problem.set('Elige la cuenta de la que sale el dinero.');
    }
    if (!/^\d{10,20}$/.test(number)) {
      return this.problem.set('El número de cuenta debe tener entre 10 y 20 dígitos.');
    }
    if (number === account.number) {
      return this.problem.set('La cuenta de destino debe ser distinta de la de origen.');
    }
    if (!amount) {
      return this.problem.set('Escribe un importe válido, por ejemplo 50.000 o 50.000,50.');
    }
    this.start();
    this.bank.recipient(number).subscribe({
      next: ({ accountId, maskedName }) => {
        this.busy.set(false);
        this.review.set({
          order: {
            sourceAccountId: account.id,
            destinationAccountId: accountId,
            amount,
            currency: account.currency,
          },
          recipient: maskedName,
          number,
          key: crypto.randomUUID(),
        });
        this.announce();
      },
      error: (error) => this.fail(explain(error)),
    });
  }

  protected send(review: Review): void {
    if (this.busy()) {
      return;
    }
    this.start();
    this.bank.transfer(review.order, review.key).subscribe({
      next: () => {
        this.busy.set(false);
        this.done.set(review);
        this.announce();
      },
      error: (error) => {
        this.uncertain.set(isUncertain(error));
        this.fail(
          this.uncertain()
            ? 'No sabemos si la transferencia se hizo. Comprueba de nuevo: no se enviará dos veces.'
            : explain(error),
        );
      },
    });
  }

  protected edit(): void {
    if (!this.busy()) {
      this.review.set(null);
      this.problem.set('');
      this.announce();
    }
  }

  protected restart(): void {
    this.done.set(null);
    this.number.set('');
    this.amount.set('');
    this.accounts.reload();
    this.edit();
  }

  private start(): void {
    this.problem.set('');
    this.busy.set(true);
  }

  private fail(message: string): void {
    this.problem.set(message);
    this.busy.set(false);
  }

  /** El contenido cambia sin cambiar de página: mover el foco al título lo avisa a quien usa lector de pantalla. */
  private announce(): void {
    this.title().nativeElement.focus();
  }
}
