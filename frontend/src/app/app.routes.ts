import { Routes } from '@angular/router';
import { redirectSignedIn, requireRole } from './core/auth.guard';

export const routes: Routes = [
  { path: '', pathMatch: 'full', canActivate: [redirectSignedIn], loadComponent: () => import('./pages/home').then((m) => m.Home) },
  {
    path: 'espace',
    canActivate: [requireRole('CLIENT')],
    children: [
      { path: '', pathMatch: 'full', title: 'Mes demandes · E-Bank', loadComponent: () => import('./pages/my-credits').then((m) => m.MyCredits) },
      { path: 'nouvelle-demande', title: 'Nouvelle demande · E-Bank', loadComponent: () => import('./pages/credit-form').then((m) => m.CreditForm) },
      { path: 'notifications', title: 'Notifications · E-Bank', loadComponent: () => import('./pages/notifications').then((m) => m.Notifications) },
      { path: 'releves', title: 'Relevés · E-Bank', loadComponent: () => import('./pages/statements').then((m) => m.Statements) },
      { path: 'telegram', title: 'Telegram · E-Bank', loadComponent: () => import('./pages/telegram').then((m) => m.Telegram) },
    ],
  },
  { path: 'conseiller', canActivate: [requireRole('CONSEILLER')], title: 'Demandes de crédit · E-Bank', loadComponent: () => import('./pages/advisor').then((m) => m.Advisor) },
  { path: '**', redirectTo: '' },
];
