import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, Subscription } from 'rxjs';
import {
  dataCivilSP,
  diasDaSemana,
  ehDataCivil,
  formatarDataHoraSP,
  hojeSP,
  horaSP,
  inicioDaSemana,
  numeroDoDia,
  paraIsoSP,
  rotuloDiaCompleto,
  rotuloDiaSemana,
  rotuloSemana,
  somarDias,
} from '../agendamento-datas';
import {
  Agendamento,
  AgendamentoStatus,
  formatarPreco,
  podeCancelar,
  podeConcluir,
  podeConfirmar,
  podeEditar,
  STATUS_ROTULOS,
} from '../agendamento.model';
import { AgendamentoService, mensagemDeErro, naoAutorizado } from '../agendamento.service';

const MAX_CHIPS = 3;

const SUCESSO: Partial<Record<AgendamentoStatus, string>> = {
  CONFIRMADO: 'Agendamento confirmado.',
  CONCLUIDO: 'Agendamento concluído.',
  CANCELADO: 'Agendamento cancelado.',
};

@Component({
  selector: 'app-agendamentos-agenda',
  imports: [RouterLink],
  templateUrl: './agendamentos-agenda.html',
  styleUrls: ['../agendamentos.scss', './agendamentos-agenda.scss'],
})
export class AgendamentosAgenda implements OnInit {
  private readonly service = inject(AgendamentoService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private loadSubscription?: Subscription;

  protected readonly maxChips = MAX_CHIPS;
  protected readonly rotuloStatus = STATUS_ROTULOS;
  protected readonly formatarPreco = formatarPreco;
  protected readonly podeEditar = podeEditar;
  protected readonly podeConfirmar = podeConfirmar;
  protected readonly podeConcluir = podeConcluir;
  protected readonly podeCancelar = podeCancelar;
  protected readonly rotuloDiaSemana = rotuloDiaSemana;
  protected readonly rotuloDiaCompleto = rotuloDiaCompleto;
  protected readonly numeroDoDia = numeroDoDia;
  protected readonly hora = horaSP;
  protected readonly formatarDataHora = formatarDataHoraSP;

  protected readonly hoje = hojeSP();
  protected readonly semanaInicio = signal(inicioDaSemana(this.hoje));
  protected readonly diaSelecionado = signal(this.hoje);
  protected readonly agendamentos = signal<Agendamento[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly actionError = signal<string | null>(null);
  protected readonly success = signal<string | null>(
    (this.router.currentNavigation()?.extras.state?.['mensagem'] as string | undefined) ?? null,
  );
  protected readonly cancelandoId = signal<number | null>(null);
  protected readonly motivo = signal('');
  protected readonly processandoId = signal<number | null>(null);

  protected readonly dias = computed(() => diasDaSemana(this.semanaInicio()));
  protected readonly rotuloDaSemana = computed(() => rotuloSemana(this.semanaInicio()));

  protected readonly porDia = computed(() => {
    const mapa = new Map<string, Agendamento[]>();
    const ordenados = [...this.agendamentos()].sort(
      (a, b) => Date.parse(a.dataHoraInicio) - Date.parse(b.dataHoraInicio) || a.id - b.id,
    );
    for (const agendamento of ordenados) {
      const dia = dataCivilSP(agendamento.dataHoraInicio);
      mapa.set(dia, [...(mapa.get(dia) ?? []), agendamento]);
    }
    return mapa;
  });
  protected readonly doDia = computed(() => this.porDia().get(this.diaSelecionado()) ?? []);

  ngOnInit(): void {
    const data = this.route.snapshot.queryParamMap.get('data');
    if (ehDataCivil(data)) {
      this.diaSelecionado.set(data);
      this.semanaInicio.set(inicioDaSemana(data));
    }
    this.load();
  }

  protected load(): void {
    this.loadSubscription?.unsubscribe();
    this.loading.set(true);
    this.loadError.set(null);
    const inicio = paraIsoSP(this.semanaInicio(), '00:00');
    const fim = paraIsoSP(somarDias(this.semanaInicio(), 7), '00:00');
    this.loadSubscription = this.service
      .listarPorPeriodo(inicio, fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (lista) => this.agendamentos.set(lista),
        error: (error: unknown) => {
          this.agendamentos.set([]);
          this.loadError.set(mensagemDeErro(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected semanaAnterior(): void {
    this.irParaDia(somarDias(this.diaSelecionado(), -7));
  }

  protected proximaSemana(): void {
    this.irParaDia(somarDias(this.diaSelecionado(), 7));
  }

  protected irParaHoje(): void {
    this.irParaDia(this.hoje);
  }

  protected selecionarDia(dia: string): void {
    this.diaSelecionado.set(dia);
    this.fecharCancelamento();
  }

  protected quantidade(dia: string): number {
    return this.porDia().get(dia)?.length ?? 0;
  }

  protected resumo(dia: string): Agendamento[] {
    return (this.porDia().get(dia) ?? []).slice(0, MAX_CHIPS);
  }

  protected rotuloDia(dia: string): string {
    const n = this.quantidade(dia);
    return `${rotuloDiaCompleto(dia)}, ${n === 0 ? 'nenhum agendamento' : n === 1 ? '1 agendamento' : `${n} agendamentos`}`;
  }

  protected terminaEmOutroDia(agendamento: Agendamento): boolean {
    return dataCivilSP(agendamento.dataHoraFim) !== dataCivilSP(agendamento.dataHoraInicio);
  }

  protected onMotivo(event: Event): void {
    this.motivo.set((event.target as HTMLTextAreaElement).value);
  }

  protected pedirCancelamento(id: number): void {
    this.actionError.set(null);
    this.success.set(null);
    this.motivo.set('');
    this.cancelandoId.set(id);
  }

  protected fecharCancelamento(): void {
    this.cancelandoId.set(null);
    this.motivo.set('');
  }

  protected confirmar(agendamento: Agendamento): void {
    this.alterarStatus(agendamento, 'CONFIRMADO');
  }

  protected concluir(agendamento: Agendamento): void {
    this.alterarStatus(agendamento, 'CONCLUIDO');
  }

  protected confirmarCancelamento(agendamento: Agendamento): void {
    this.alterarStatus(agendamento, 'CANCELADO', this.motivo().trim());
  }

  private alterarStatus(
    agendamento: Agendamento,
    status: AgendamentoStatus,
    motivo?: string,
  ): void {
    if (this.processandoId() !== null) return;
    this.processandoId.set(agendamento.id);
    this.actionError.set(null);
    this.success.set(null);
    this.service
      .alterarStatus(agendamento.id, status, motivo)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processandoId.set(null)),
      )
      .subscribe({
        next: (atualizado) => {
          this.agendamentos.update((lista) =>
            lista.map((item) => (item.id === atualizado.id ? atualizado : item)),
          );
          this.fecharCancelamento();
          this.success.set(SUCESSO[status] ?? null);
        },
        error: (error: unknown) => {
          this.fecharCancelamento();
          this.actionError.set(mensagemDeErro(error, 'status'));
          if (this.tratarSessaoExpirada(error)) return;
          // 404/409 mean the agenda changed elsewhere: resynchronize with the server.
          const codigo = (error as { status?: number }).status;
          if (codigo === 404 || codigo === 409) this.load();
        },
      });
  }

  // Moving a week keeps the same weekday selected; "Hoje" selects today.
  private irParaDia(dia: string): void {
    this.semanaInicio.set(inicioDaSemana(dia));
    this.diaSelecionado.set(dia);
    this.fecharCancelamento();
    this.actionError.set(null);
    this.success.set(null);
    this.load();
  }

  private tratarSessaoExpirada(error: unknown): boolean {
    if (!naoAutorizado(error)) return false;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
    return true;
  }
}
