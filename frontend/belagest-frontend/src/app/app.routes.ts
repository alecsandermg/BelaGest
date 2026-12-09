import { Routes } from '@angular/router';
import { authGuard } from './core/guards/auth.guard';

const placeholder = () =>
  import('./shared/components/module-placeholder/module-placeholder').then(
    (m) => m.ModulePlaceholder,
  );

export const routes: Routes = [
  {
    path: 'login',
    loadComponent: () => import('./features/login/login').then((m) => m.Login),
  },
  {
    path: '',
    // canActivate does not re-run when moving between sibling children, so
    // canActivateChild keeps every navigation inside the layout protected.
    canActivate: [authGuard],
    canActivateChild: [authGuard],
    loadComponent: () =>
      import('./core/layout/main-layout/main-layout').then((m) => m.MainLayout),
    children: [
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        title: 'Dashboard',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      { path: 'clientes', title: 'Clientes', loadComponent: placeholder },
      { path: 'servicos', title: 'Serviços', loadComponent: placeholder },
      { path: 'agendamentos', title: 'Agendamentos', loadComponent: placeholder },
      { path: 'financeiro', title: 'Financeiro', loadComponent: placeholder },
    ],
  },
  { path: '**', redirectTo: 'dashboard' },
];
