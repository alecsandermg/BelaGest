import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { finalize, Subscription } from 'rxjs';
import {
  dataCivilSP,
  formatarDataCivil,
  hojeSP,
  horaSP,
  paraIsoSP,
  rotuloDiaSemana,
  somarDias,
} from '../agendamentos/agendamento-datas';
import { Agendamento, AgendamentoStatus, STATUS_ROTULOS } from '../agendamentos/agendamento.model';
import { AgendamentoService, mensagemDeErro, naoAutorizado } from '../agendamentos/agendamento.service';
import { ClienteService } from '../clientes/cliente.service';
import { FinanceiroService, mensagemDeErroFinanceiro } from '../financeiro/financeiro.service';
import { formatarMoeda, mesAtual } from '../financeiro/financeiro-periodo';
import { contarDoDia, janelaDeAgendamentos, proximosAgendamentos } from './dashboard-resumo';

type EstadoKpi = 'carregando' | 'indisponivel' | 'valor';

interface Kpi {
  label: string;
  estado: EstadoKpi;
  valor?: number | string;
}

interface ProximoAgendamento {
  id: number;
  inicio: string;
  hora: string;
  /** Only set when the appointment does not start today. */
  data: string | null;
  clienteNome: string;
  servicos: string;
  status: AgendamentoStatus;
  rotuloStatus: string;
}

interface QuickAction {
  label: string;
  path: string;
}

const estadoDe = (loading: boolean, erro: string | null): EstadoKpi =>
  loading ? 'carregando' : erro ? 'indisponivel' : 'valor';

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard implements OnInit {
  private readonly agendamentoService = inject(AgendamentoService);
  private readonly clienteService = inject(ClienteService);
  private readonly financeiroService = inject(FinanceiroService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private clientesSubscription?: Subscription;
  private agendamentosSubscription?: Subscription;
  private atendimentosSubscription?: Subscription;
  private faturamentoSubscription?: Subscription;
  private redirecionando = false;

  protected readonly clientesTotal = signal<number | null>(null);
  protected readonly clientesLoading = signal(true);
  protected readonly clientesError = signal<string | null>(null);

  // "Today" and "now" are captured on every load, never at construction time.
  private readonly hoje = signal(hojeSP());
  protected readonly agendamentosHoje = signal<number | null>(null);
  protected readonly proximos = signal<Agendamento[]>([]);
  protected readonly agendamentosLoading = signal(true);
  protected readonly agendamentosError = signal<string | null>(null);

  protected readonly atendimentosMes = signal<number | null>(null);
  protected readonly atendimentosLoading = signal(true);
  protected readonly atendimentosError = signal<string | null>(null);

  protected readonly faturamentoMes = signal<number | null>(null);
  protected readonly faturamentoLoading = signal(true);
  protected readonly faturamentoError = signal<string | null>(null);

  protected readonly kpis = computed<Kpi[]>(() => [
    {
      label: 'Clientes',
      estado: estadoDe(this.clientesLoading(), this.clientesError()),
      valor: this.clientesTotal() ?? undefined,
    },
    {
      label: 'Agendamentos hoje',
      estado: estadoDe(this.agendamentosLoading(), this.agendamentosError()),
      valor: this.agendamentosHoje() ?? undefined,
    },
    {
      label: 'Atendimentos',
      estado: estadoDe(this.atendimentosLoading(), this.atendimentosError()),
      valor: this.atendimentosMes() ?? undefined,
    },
    {
      label: 'Faturamento',
      estado: estadoDe(this.faturamentoLoading(), this.faturamentoError()),
      valor: this.faturamentoFormatado(),
    },
  ]);

  private readonly faturamentoFormatado = computed(() => {
    const valor = this.faturamentoMes();
    return valor === null ? undefined : formatarMoeda(valor);
  });

  protected readonly itensProximos = computed<ProximoAgendamento[]>(() =>
    this.proximos().map((a) => {
      const dia = dataCivilSP(a.dataHoraInicio);
      return {
        id: a.id,
        inicio: a.dataHoraInicio,
        hora: horaSP(a.dataHoraInicio),
        data: dia === this.hoje() ? null : `${rotuloDiaSemana(dia)}, ${formatarDataCivil(dia)}`,
        clienteNome: a.clienteNome,
        servicos: a.servicos.map((s) => s.nome).join(', '),
        status: a.status,
        rotuloStatus: STATUS_ROTULOS[a.status],
      };
    }),
  );

  protected readonly quickActions: QuickAction[] = [
    { label: 'Nova cliente', path: '/clientes' },
    { label: 'Agendar horário', path: '/agendamentos' },
    { label: 'Novo atendimento', path: '/agendamentos' },
    { label: 'Novo serviço', path: '/servicos' },
  ];

  ngOnInit(): void {
    this.carregarClientes();
    this.carregarAgendamentos();
    this.carregarAtendimentos();
    this.carregarFaturamento();
  }

  /** Completed appointments of the current São Paulo month, by appointment date. */
  protected carregarAtendimentos(): void {
    this.atendimentosSubscription?.unsubscribe();
    this.atendimentosLoading.set(true);
    this.atendimentosError.set(null);
    const { inicio, fim } = mesAtual();
    this.atendimentosSubscription = this.agendamentoService
      .listarPorPeriodo(paraIsoSP(inicio, '00:00'), paraIsoSP(somarDias(fim, 1), '00:00'))
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.atendimentosLoading.set(false)),
      )
      .subscribe({
        next: (lista) =>
          this.atendimentosMes.set(lista.filter((a) => a.status === 'CONCLUIDO').length),
        error: (error: unknown) => {
          this.atendimentosMes.set(null);
          this.atendimentosError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  /** Gross revenue received this month, exactly as the financial overview reports it. */
  protected carregarFaturamento(): void {
    this.faturamentoSubscription?.unsubscribe();
    this.faturamentoLoading.set(true);
    this.faturamentoError.set(null);
    const { inicio, fim } = mesAtual();
    this.faturamentoSubscription = this.financeiroService
      .resumo(inicio, fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.faturamentoLoading.set(false)),
      )
      .subscribe({
        next: (resumo) => this.faturamentoMes.set(resumo.receitaBruta),
        error: (error: unknown) => {
          this.faturamentoMes.set(null);
          this.faturamentoError.set(mensagemDeErroFinanceiro(error));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected carregarClientes(): void {
    this.clientesSubscription?.unsubscribe();
    this.clientesLoading.set(true);
    this.clientesError.set(null);
    this.clientesSubscription = this.clienteService
      .listar()
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.clientesLoading.set(false)),
      )
      .subscribe({
        next: (lista) => this.clientesTotal.set(lista.length),
        error: (error: unknown) => {
          this.clientesError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected carregarAgendamentos(): void {
    this.agendamentosSubscription?.unsubscribe();
    this.agendamentosLoading.set(true);
    this.agendamentosError.set(null);

    const agora = new Date();
    const periodo = janelaDeAgendamentos(agora);
    this.hoje.set(periodo.hoje);

    this.agendamentosSubscription = this.agendamentoService
      .listarPorPeriodo(periodo.inicio, periodo.fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.agendamentosLoading.set(false)),
      )
      .subscribe({
        next: (lista) => {
          this.agendamentosHoje.set(contarDoDia(lista, periodo.hoje));
          this.proximos.set(proximosAgendamentos(lista, agora));
        },
        error: (error: unknown) => {
          this.agendamentosHoje.set(null);
          this.proximos.set([]);
          this.agendamentosError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  // The interceptor has already cleared the session; send the user back to where they were.
  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
