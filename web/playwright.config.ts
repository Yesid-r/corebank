import { defineConfig, devices } from '@playwright/test';

// Usa la aplicación real: necesita los servicios, la API y los datos de demostración (README).
export default defineConfig({
  testDir: 'e2e',
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: 'http://localhost:4200',
    locale: 'es-CO',
    timezoneId: 'America/Bogota',
    screenshot: 'only-on-failure',
    launchOptions: { executablePath: process.env['CHROME_PATH'] },
  },
  projects: [
    { name: 'escritorio', use: devices['Desktop Chrome'] },
    { name: 'teléfono', use: devices['Pixel 7'] },
  ],
  webServer: { command: 'npm start', url: 'http://localhost:4200', reuseExistingServer: true },
});
