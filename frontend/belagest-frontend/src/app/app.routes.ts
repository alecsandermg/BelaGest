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
    loadComponent: () => import('./core/layout/main-layout/main-layout').then((m) => m.MainLayout),
    children: [
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        title: 'Dashboard',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      {
        path: 'clientes',
        children: [
          {
            path: '',
            title: 'Clientes',
            loadComponent: () =>
              import('./features/clientes/clientes-list/clientes-list').then((m) => m.ClientesList),
          },
          {
            path: 'novo',
            title: 'Nova cliente',
            loadComponent: () =>
              import('./features/clientes/cliente-form/cliente-form').then((m) => m.ClienteForm),
          },
          {
            path: ':id/editar',
            title: 'Editar cliente',
            loadComponent: () =>
              import('./features/clientes/cliente-form/cliente-form').then((m) => m.ClienteForm),
          },
          {
            path: ':id',
            title: 'Cliente',
            loadComponent: () =>
              import('./features/clientes/cliente-detail/cliente-detail').then(
                (m) => m.ClienteDetail,
              ),
          },
        ],
      },
      {
        path: 'servicos',
        children: [
          {
            path: '',
            title: 'Serviços',
            loadComponent: () =>
              import('./features/servicos/servicos-list/servicos-list').then((m) => m.ServicosList),
          },
          {
            path: 'novo',
            title: 'Novo serviço',
            loadComponent: () =>
              import('./features/servicos/servico-form/servico-form').then((m) => m.ServicoForm),
          },
          {
            path: ':id/editar',
            title: 'Editar serviço',
            loadComponent: () =>
              import('./features/servicos/servico-form/servico-form').then((m) => m.ServicoForm),
          },
          {
            path: ':id',
            title: 'Serviço',
            loadComponent: () =>
              import('./features/servicos/servico-detail/servico-detail').then(
                (m) => m.ServicoDetail,
              ),
          },
        ],
      },
      {
        path: 'agendamentos',
        children: [
          {
            path: '',
            title: 'Agendamentos',
            loadComponent: () =>
              import('./features/agendamentos/agendamentos-agenda/agendamentos-agenda').then(
                (m) => m.AgendamentosAgenda,
              ),
          },
          {
            path: 'novo',
            title: 'Novo agendamento',
            loadComponent: () =>
              import('./features/agendamentos/agendamento-form/agendamento-form').then(
                (m) => m.AgendamentoForm,
              ),
          },
          {
            path: ':id/editar',
            title: 'Editar agendamento',
            loadComponent: () =>
              import('./features/agendamentos/agendamento-form/agendamento-form').then(
                (m) => m.AgendamentoForm,
              ),
          },
        ],
      },
      { path: 'financeiro', title: 'Financeiro', loadComponent: placeholder },
    ],
  },
  { path: '**', redirectTo: 'dashboard' },
];
