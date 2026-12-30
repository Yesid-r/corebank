import { bootstrapApplication } from '@angular/platform-browser';
import { App } from './app/app';
import { appConfig } from './app/app.config';

bootstrapApplication(App, appConfig).catch((error) => {
  console.error(error);
  document.body.innerHTML =
    '<main><h1>No se pudo iniciar</h1><p role="alert">El servicio de identidad no responde. Comprueba que esté en marcha y recarga la página.</p></main>';
});
