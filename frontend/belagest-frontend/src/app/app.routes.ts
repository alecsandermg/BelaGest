import { Routes } from '@angular/router';
import { authGuard } from './core/guards/auth.guard';

export const routes: Routes = [
  {
    path: 'login',
    loadComponent: () => import('./features/login/login').then((m) => m.Login),
  },
  {
    path: 'cadastro',
    title: 'Criar conta',
    loadComponent: () => import('./features/cadastro/cadastro').then((m) => m.Cadastro),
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
            path: ':id/anamneses/nova',
            title: 'Nova anamnese',
            canDeactivate: [(form: { podeSair(): boolean }) => form.podeSair()],
            loadComponent: () =>
              import('./features/clientes/anamnese/anamnese-form/anamnese-form').then(
                (m) => m.AnamneseForm,
              ),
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
      {
        path: 'financeiro',
        loadComponent: () =>
          import('./features/financeiro/financeiro-shell/financeiro-shell').then(
            (m) => m.FinanceiroShell,
          ),
        children: [
          {
            path: '',
            title: 'Financeiro',
            loadComponent: () =>
              import('./features/financeiro/visao-geral/visao-geral').then((m) => m.VisaoGeral),
          },
          {
            path: 'lancamentos',
            children: [
              {
                path: '',
                title: 'Lançamentos',
                loadComponent: () =>
                  import('./features/financeiro/lancamentos-list/lancamentos-list').then(
                    (m) => m.LancamentosList,
                  ),
              },
              {
                path: 'novo',
                title: 'Novo lançamento',
                loadComponent: () =>
                  import('./features/financeiro/lancamento-form/lancamento-form').then(
                    (m) => m.LancamentoForm,
                  ),
              },
              {
                path: ':id/editar',
                title: 'Editar lançamento',
                loadComponent: () =>
                  import('./features/financeiro/lancamento-form/lancamento-form').then(
                    (m) => m.LancamentoForm,
                  ),
              },
              {
                path: ':id',
                title: 'Lançamento',
                loadComponent: () =>
                  import('./features/financeiro/lancamento-detail/lancamento-detail').then(
                    (m) => m.LancamentoDetail,
                  ),
              },
            ],
          },
          {
            path: 'a-receber',
            title: 'Contas a receber',
            data: { tipo: 'RECEITA' },
            loadComponent: () =>
              import('./features/financeiro/pendentes/pendentes').then((m) => m.Pendentes),
          },
          {
            path: 'a-pagar',
            title: 'Contas a pagar',
            data: { tipo: 'DESPESA' },
            loadComponent: () =>
              import('./features/financeiro/pendentes/pendentes').then((m) => m.Pendentes),
          },
          {
            path: 'categorias',
            title: 'Categorias',
            loadComponent: () =>
              import('./features/financeiro/categorias/categorias').then((m) => m.Categorias),
          },
          {
            path: 'despesas-recorrentes',
            title: 'Despesas recorrentes',
            loadComponent: () =>
              import('./features/financeiro/despesas-recorrentes/despesas-recorrentes').then(
                (m) => m.DespesasRecorrentes,
              ),
          },
        ],
      },
    ],
  },
  { path: '**', redirectTo: 'dashboard' },
];
