import { Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

interface FinanceiroLink {
  label: string;
  path: string;
  exact: boolean;
}

/** Frame of the Financeiro module: section navigation above the routed page. */
@Component({
  selector: 'app-financeiro-shell',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './financeiro-shell.html',
  styleUrl: './financeiro-shell.scss',
})
export class FinanceiroShell {
  protected readonly links: FinanceiroLink[] = [
    { label: 'Visão geral', path: '/financeiro', exact: true },
    { label: 'Lançamentos', path: '/financeiro/lancamentos', exact: false },
    { label: 'A receber', path: '/financeiro/a-receber', exact: false },
    { label: 'A pagar', path: '/financeiro/a-pagar', exact: false },
    { label: 'Categorias', path: '/financeiro/categorias', exact: false },
    { label: 'Despesas recorrentes', path: '/financeiro/despesas-recorrentes', exact: false },
  ];
}
