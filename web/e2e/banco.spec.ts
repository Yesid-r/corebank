import AxeBuilder from '@axe-core/playwright';
import { expect, Page, test } from '@playwright/test';

test('Ana transfiere usando solo el teclado y un doble clic no repite el envío', async ({
  page,
  browser,
}) => {
  const luis = await browser.newPage();
  await login(luis, 'luis');
  const number = (await luis.getByRole('listitem').getByRole('link').first().innerText()).match(
    /\d+/,
  )![0];
  await luis.close();

  await login(page, 'ana');
  await expectAccessible(page);
  const before = await balance(page);

  await tabTo(page, 'link', 'Transferir');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { name: 'Transferir' })).toBeVisible();
  await expect(page.getByLabel('Desde')).not.toHaveValue('');
  await expectAccessible(page);

  await tabTo(page, 'button', 'Revisar');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('alert')).toContainText('número de cuenta');
  await expectAccessible(page);

  await tabTo(page, 'textbox', 'Número de cuenta de destino');
  await page.keyboard.type(number);
  await page.keyboard.press('Tab');
  await page.keyboard.type('1.500,50');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { name: 'Revisa antes de enviar' })).toBeFocused();
  await expect(page.getByText('L*** P***')).toBeVisible();
  await expectAccessible(page);

  let sent = 0;
  page.on('request', (request) => {
    sent += Number(request.method() === 'POST' && request.url().endsWith('/transfers'));
  });
  await tabTo(page, 'button', 'Transferir');
  await page.keyboard.press('Enter');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { name: 'Transferencia hecha' })).toBeFocused();
  expect(sent).toBe(1);
  await expectAccessible(page);

  await page.getByRole('link', { name: 'Ver los movimientos' }).click();
  await expect(page.getByRole('row').nth(1)).toContainText('Transferencia enviada');
  await expect(page.getByRole('row').nth(1)).toContainText('1.500,50');
  await expectAccessible(page);

  await page.getByRole('link', { name: 'Cuentas', exact: true }).click();
  expect(before - (await balance(page))).toBe(150050n);
});

test('explica que no alcanza el saldo y deja corregir', async ({ page }) => {
  await login(page, 'ana');
  const accounts = page.getByRole('listitem').getByRole('link');
  const own = (await accounts.nth(1).innerText()).match(/\d+/)![0];
  await page.getByRole('link', { name: 'Transferir' }).click();
  await page.getByLabel('Número de cuenta de destino').fill(own);
  await page.getByLabel('Importe en pesos').fill('999.999.999');
  await page.getByRole('button', { name: 'Revisar' }).click();
  await page.getByRole('button', { name: 'Transferir' }).click();
  await expect(page.getByRole('alert')).toContainText('no tiene saldo suficiente');
  await page.getByRole('button', { name: 'Corregir' }).click();
  await expect(page.getByLabel('Importe en pesos')).toHaveValue('999.999.999');
});

async function login(page: Page, username: string): Promise<void> {
  await page.goto('/');
  await page.locator('#username').fill(username);
  await page.locator('#password').fill(process.env['DEMO_USERS_PASSWORD'] ?? '');
  await page.locator('#kc-login').click();
  await expect(page.getByRole('heading', { name: 'Tus cuentas' })).toBeVisible();
  await expect(page.getByRole('listitem').getByRole('link').first()).toBeVisible();
}

async function expectAccessible(page: Page): Promise<void> {
  const { violations } = await new AxeBuilder({ page }).analyze();
  expect(violations).toEqual([]);
}

/** Saldo de la primera cuenta, en centavos. */
async function balance(page: Page): Promise<bigint> {
  const text = await page.getByRole('listitem').locator('strong').first().innerText();
  return BigInt(text.replace(/\D/g, ''));
}

async function tabTo(page: Page, role: 'link' | 'button' | 'textbox', name: string): Promise<void> {
  const target = page.getByRole(role, { name, exact: true });
  for (let i = 0; i < 15; i++) {
    if (await target.evaluate((element) => element === document.activeElement)) {
      return;
    }
    await page.keyboard.press('Tab');
  }
  throw new Error(`No se llega con el teclado a ${name}`);
}
