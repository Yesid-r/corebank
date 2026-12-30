import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Account } from './bank';
import { API_URL } from './config';
import { TransferPage } from './transfer-page';

const ACCOUNT: Account = {
  id: 'origen',
  number: '111111111111',
  type: 'SAVINGS',
  currency: 'COP',
  status: 'ACTIVE',
  available: '100000.00',
};

describe('TransferPage', () => {
  let fixture: ComponentFixture<TransferPage>;
  let api: HttpTestingController;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TransferPage);
    fixture.detectChanges();
    api.expectOne(`${API_URL}/accounts`).flush([ACCOUNT]);
    await fixture.whenStable();
  });

  it('un doble clic envía una sola solicitud', async () => {
    await review();
    button('Transferir').click();
    button('Transferir').click();

    const sent = api.expectOne(`${API_URL}/transfers`);
    expect(sent.request.body).toEqual({
      sourceAccountId: 'origen',
      destinationAccountId: 'destino',
      amount: '50000',
      currency: 'COP',
    });
    sent.flush({});
    await fixture.whenStable();
    expect(text()).toContain('Enviaste $ 50.000,00 a L*** P***');
  });

  it('si no sabe qué pasó, repite con la misma clave y no deja cambiar el importe', async () => {
    await review();
    button('Transferir').click();
    const first = api.expectOne(`${API_URL}/transfers`);
    first.error(new ProgressEvent('sin conexión'));
    await fixture.whenStable();

    expect(text()).toContain('No sabemos si la transferencia se hizo');
    expect(text()).not.toContain('Corregir');
    button('Comprobar de nuevo').click();
    const second = api.expectOne(`${API_URL}/transfers`);
    expect(second.request.headers.get('Idempotency-Key')).toBe(
      first.request.headers.get('Idempotency-Key'),
    );
  });

  it('después de un rechazo, corregir crea una clave nueva', async () => {
    await review();
    button('Transferir').click();
    const rejected = api.expectOne(`${API_URL}/transfers`);
    rejected.flush({ code: 'INSUFFICIENT_FUNDS' }, { status: 422, statusText: 'Rechazada' });
    await fixture.whenStable();
    expect(text()).toContain('no tiene saldo suficiente');

    button('Corregir').click();
    await fixture.whenStable();
    await review();
    button('Transferir').click();
    const retried = api.expectOne(`${API_URL}/transfers`);
    expect(retried.request.headers.get('Idempotency-Key')).not.toBe(
      rejected.request.headers.get('Idempotency-Key'),
    );
  });

  async function review(): Promise<void> {
    type('destino', '222222222222');
    type('importe', '50.000');
    button('Revisar').click();
    api
      .expectOne(`${API_URL}/recipients/222222222222`)
      .flush({ accountId: 'destino', maskedName: 'L*** P***' });
    await fixture.whenStable();
  }

  const page = () => fixture.nativeElement as HTMLElement;
  const text = () => page().textContent ?? '';
  const button = (name: string) =>
    [...page().querySelectorAll('button')].find((item) => item.textContent?.trim() === name)!;

  function type(id: string, value: string): void {
    const field = page().querySelector<HTMLInputElement>(`#${id}`)!;
    field.value = value;
    field.dispatchEvent(new Event('input'));
  }
});
