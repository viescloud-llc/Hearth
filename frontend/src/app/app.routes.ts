import { Routes } from '@angular/router';

import { instanceAdmin, registrationOpen, setupPage, signedIn, signedOut } from './core/guards';
import { Account } from './pages/account';
import { AdminSettings } from './pages/admin/admin-settings';
import { AdminUsers } from './pages/admin/admin-users';
import { Connections } from './pages/connections';
import { Home } from './pages/home';
import { Household } from './pages/household';
import { Notifications } from './pages/notifications';
import { Login } from './pages/login';
import { Register } from './pages/register';
import { Setup } from './pages/setup';

export const routes: Routes = [
  { path: 'setup', component: Setup, canActivate: [setupPage] },
  { path: 'login', component: Login, canActivate: [signedOut] },
  { path: 'register', component: Register, canActivate: [signedOut, registrationOpen] },
  { path: '', component: Home, pathMatch: 'full', canActivate: [signedIn] },
  { path: 'households/:id', component: Household, canActivate: [signedIn] },
  { path: 'connections', component: Connections, canActivate: [signedIn] },
  { path: 'notifications', component: Notifications, canActivate: [signedIn] },
  { path: 'account', component: Account, canActivate: [signedIn] },
  { path: 'admin/settings', component: AdminSettings, canActivate: [signedIn, instanceAdmin] },
  { path: 'admin/users', component: AdminUsers, canActivate: [signedIn, instanceAdmin] },
  { path: '**', redirectTo: '' },
];
