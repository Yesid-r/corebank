import { Pipe, PipeTransform } from '@angular/core';

const PLAIN = /^\d+(,\d{1,2})?$/;
const WITH_THOUSANDS = /^\d{1,3}(\.\d{3})+(,\d{1,2})?$/;

/**
 * Convierte lo que escribe una persona en Colombia (50.000,50) en lo que espera la API (50000.50). Devuelve null si no
 * se entiende: es mejor preguntar que adivinar si 50.50 son cincuenta pesos o cinco mil.
 */
export function parseAmount(text: string): string | null {
  const clean = text.replace(/[$\s]/g, '');
  if (!PLAIN.test(clean) && !WITH_THOUSANDS.test(clean)) {
    return null;
  }
  const amount = clean.replaceAll('.', '').replace(',', '.');
  return amount.length <= 17 && /[1-9]/.test(amount) ? amount : null;
}

/** 50000.50 se muestra como $ 50.000,50. Trabaja con el texto, sin pasar por un número. */
export function formatAmount(amount: string): string {
  const [whole, cents = ''] = amount.split('.');
  return `$ ${whole.replace(/\B(?=(\d{3})+$)/g, '.')},${cents.padEnd(2, '0')}`;
}

@Pipe({ name: 'pesos' })
export class PesosPipe implements PipeTransform {
  transform = formatAmount;
}
