import { formatAmount, parseAmount } from './money';

describe('importes', () => {
  it.each([
    ['50000', '50000'],
    ['50.000', '50000'],
    ['$ 1.250.000,5', '1250000.5'],
    ['0,01', '0.01'],
  ])('entiende %s', (text, amount) => expect(parseAmount(text)).toBe(amount));

  it.each(['', '0', '0,00', '50.50', '1,234.00', '-5', '1e3', '10,005', '9'.repeat(18)])(
    'no adivina con "%s"',
    (text) => expect(parseAmount(text)).toBeNull(),
  );

  it('muestra importes que no caben en un número de JavaScript', () => {
    expect(formatAmount('90071992547409931.10')).toBe('$ 90.071.992.547.409.931,10');
    expect(formatAmount('999')).toBe('$ 999,00');
  });
});
