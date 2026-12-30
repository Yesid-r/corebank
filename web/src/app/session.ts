import { HttpInterceptorFn } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import Keycloak from 'keycloak-js';
import { from, switchMap } from 'rxjs';
import { API_URL, IDENTITY_URL } from './config';

/** La sesión vive en memoria. Guardar el token en localStorage lo dejaría al alcance de cualquier script. */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly keycloak = new Keycloak({
    url: IDENTITY_URL,
    realm: 'corebank',
    clientId: 'corebank-web',
  });

  async start(): Promise<void> {
    await this.keycloak.init({
      onLoad: 'login-required',
      pkceMethod: 'S256',
      checkLoginIframe: false,
    });
  }

  /** Renueva el token si le quedan menos de 30 segundos. Si la sesión terminó, vuelve a pedir el ingreso. */
  async token(): Promise<string> {
    try {
      await this.keycloak.updateToken(30);
    } catch {
      await this.keycloak.login();
    }
    return this.keycloak.token ?? '';
  }

  logout(): void {
    void this.keycloak.logout({ redirectUri: `${location.origin}/` });
  }
}

/** El token solo viaja a nuestra API, nunca a otra dirección. */
export const addToken: HttpInterceptorFn = (request, next) => {
  if (!request.url.startsWith(`${API_URL}/`)) {
    return next(request);
  }
  return from(inject(Session).token()).pipe(
    switchMap((token) => next(request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }))),
  );
};
