import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { Session } from './session';

@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  template: `
    <a class="skip" href="#contenido" (click)="skip($event, content)">Ir al contenido</a>
    <header>
      <span class="brand">CoreBank 360</span>
      <nav aria-label="Principal">
        <a
          routerLink="/"
          routerLinkActive="current"
          ariaCurrentWhenActive="page"
          [routerLinkActiveOptions]="{ exact: true }"
          >Cuentas</a
        >
        <a routerLink="/transferir" routerLinkActive="current" ariaCurrentWhenActive="page"
          >Transferir</a
        >
      </nav>
      <button type="button" class="quiet" (click)="session.logout()">Salir</button>
    </header>
    <main #content id="contenido" tabindex="-1"><router-outlet /></main>
  `,
})
export class App {
  protected readonly session = inject(Session);

  // Con <base href="/">, un enlace a #contenido cambiaría de página.
  protected skip(event: Event, content: HTMLElement): void {
    event.preventDefault();
    content.focus();
  }
}
