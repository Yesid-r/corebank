import { Component, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Bank, explain } from './bank';
import { PesosPipe } from './money';

@Component({
  imports: [PesosPipe, RouterLink],
  template: `
    <h1>Tus cuentas</h1>
    @if (accounts.isLoading()) {
      <p role="status">Consultando tus cuentas…</p>
    } @else if (accounts.error(); as error) {
      <p role="alert" class="problem">{{ explain(error) }}</p>
      <button type="button" (click)="accounts.reload()">Intentar de nuevo</button>
    } @else {
      <ul class="accounts">
        @for (account of accounts.value(); track account.id) {
          <li>
            <a [routerLink]="['/cuentas', account.id]">
              {{ account.type === 'SAVINGS' ? 'Ahorros' : 'Corriente' }} {{ account.number }}
            </a>
            @if (account.status !== 'ACTIVE') {
              <span class="tag">{{ account.status === 'BLOCKED' ? 'Bloqueada' : 'Cerrada' }}</span>
            }
            <strong>{{ account.available | pesos }}</strong>
          </li>
        } @empty {
          <li>Todavía no tienes cuentas. El banco debe abrirte una.</li>
        }
      </ul>
    }
  `,
})
export class AccountsPage {
  private readonly bank = inject(Bank);
  protected readonly accounts = rxResource({ stream: () => this.bank.accounts() });
  protected readonly explain = explain;
}
