import { Routes } from '@angular/router';
import { AccountPage } from './account-page';
import { AccountsPage } from './accounts-page';
import { TransferPage } from './transfer-page';

export const routes: Routes = [
  { path: '', component: AccountsPage, title: 'Tus cuentas · CoreBank 360' },
  { path: 'cuentas/:id', component: AccountPage, title: 'Movimientos · CoreBank 360' },
  { path: 'transferir', component: TransferPage, title: 'Transferir · CoreBank 360' },
  { path: '**', redirectTo: '' },
];
