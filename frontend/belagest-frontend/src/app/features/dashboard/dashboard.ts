import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

interface Kpi {
  label: string;
}

interface QuickAction {
  label: string;
  path: string;
}

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard {
  // Metric APIs do not exist yet, so no values are held here: every KPI renders "—".
  protected readonly kpis: Kpi[] = [
    { label: 'Clientes' },
    { label: 'Agendamentos' },
    { label: 'Atendimentos' },
    { label: 'Faturamento' },
  ];

  protected readonly quickActions: QuickAction[] = [
    { label: 'Nova cliente', path: '/clientes' },
    { label: 'Agendar horário', path: '/agendamentos' },
    { label: 'Novo atendimento', path: '/agendamentos' },
    { label: 'Novo serviço', path: '/servicos' },
  ];
}
