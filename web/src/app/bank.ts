import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_URL } from './config';

// Los importes son texto en todo el recorrido: un número de JavaScript pierde centavos si es muy grande.
export interface Account {
  id: string;
  number: string;
  type: 'SAVINGS' | 'CHECKING';
  currency: string;
  status: 'ACTIVE' | 'BLOCKED' | 'CLOSED';
  available: string;
}

export interface Movement {
  id: string;
  type: 'OPENING' | 'TRANSFER' | 'REVERSAL' | 'ADJUSTMENT';
  direction: 'IN' | 'OUT';
  amount: string;
  currency: string;
  effectiveAt: string;
}

export interface MovementsPage {
  movements: Movement[];
  nextCursor: string | null;
}

export interface Recipient {
  accountId: string;
  maskedName: string;
}

export interface TransferOrder {
  sourceAccountId: string;
  destinationAccountId: string;
  amount: string;
  currency: string;
}

@Injectable({ providedIn: 'root' })
export class Bank {
  private readonly http = inject(HttpClient);

  accounts(): Observable<Account[]> {
    return this.http.get<Account[]>(`${API_URL}/accounts`);
  }

  movements(accountId: string, cursor: string | null): Observable<MovementsPage> {
    const params: Record<string, string> = cursor ? { cursor } : {};
    return this.http.get<MovementsPage>(`${API_URL}/accounts/${accountId}/movements`, { params });
  }

  recipient(accountNumber: string): Observable<Recipient> {
    return this.http.get<Recipient>(`${API_URL}/recipients/${encodeURIComponent(accountNumber)}`);
  }

  /** La clave identifica la intención de la persona. Repetir con la misma clave no mueve el dinero otra vez. */
  transfer(order: TransferOrder, key: string): Observable<unknown> {
    return this.http.post(`${API_URL}/transfers`, order, { headers: { 'Idempotency-Key': key } });
  }
}

const MESSAGES: Record<string, string> = {
  INSUFFICIENT_FUNDS: 'La cuenta no tiene saldo suficiente. No se movió dinero.',
  ACCOUNT_NOT_OPERATIONAL: 'Una de las cuentas no está activa. No se movió dinero.',
  ACCOUNT_NOT_FOUND: 'No encontramos esa cuenta. Revisa el número.',
  INVALID_QUERY: 'El número de cuenta debe tener entre 10 y 20 dígitos.',
  CUSTOMER_NOT_OPERATIONAL: 'Tu usuario no está activo. Comunícate con el banco.',
  FORBIDDEN: 'Tu usuario no puede usar esta aplicación. Ingresa como cliente.',
};

export function explain(error: unknown): string {
  const code = error instanceof HttpErrorResponse ? error.error?.code : undefined;
  return MESSAGES[code] ?? 'El banco no pudo responder. Intenta de nuevo en un momento.';
}

/** Sin respuesta, 409 o 5xx: la transferencia pudo haberse hecho. Solo un rechazo claro es definitivo. */
export function isUncertain(error: unknown): boolean {
  return (
    !(error instanceof HttpErrorResponse) ||
    error.status === 0 ||
    error.status === 409 ||
    error.status >= 500
  );
}
