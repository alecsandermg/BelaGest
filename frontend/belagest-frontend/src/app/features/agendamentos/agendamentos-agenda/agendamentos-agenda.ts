import {
  afterNextRender,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  OnInit,
  signal,
  viewChild,
} from '@angular/core';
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
import { AgendamentoCancelamentoResponse } from '../agendamento-cancelamento.model';
import { AgendamentoCancelamento } from '../agendamento-cancelamento/agendamento-cancelamento';
import { recebidoLiquido, saldoRestante } from '../agendamento-saldo';
import { Lancamento } from '../../financeiro/financeiro.model';
import { LancamentoForm } from '../../financeiro/lancamento-form/lancamento-form';

const MAX_CHIPS = 3;

/** Financial situation of a completed appointment, always as last answered by the API. */
type Saldo =
  | { estado: 'carregando' }
  | { estado: 'erro'; mensagem: string }
  | { estado: 'ok'; recebido: number; restante: number };

const SUCESSO: Partial<Record<AgendamentoStatus, string>> = {
  CONFIRMADO: 'Agendamento confirmado.',
};

@Component({
  selector: 'app-agendamentos-agenda',
  imports: [RouterLink, AgendamentoCancelamento, LancamentoForm],
  templateUrl: './agendamentos-agenda.html',
  styleUrls: ['../agendamentos.scss', './agendamentos-agenda.scss'],
})
export class AgendamentosAgenda implements OnInit {
  private readonly service = inject(AgendamentoService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private loadSubscription?: Subscription;
  private readonly injector = inject(Injector);
  private readonly consultasDeSaldo = new Map<number, Subscription>();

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
  protected readonly processandoId = signal<number | null>(null);
  /** Optional payment step offered after completing an appointment. */
  protected readonly recebimento = signal<{ id: number; formulario: boolean } | null>(null);
  private readonly tituloRecebimento = viewChild<ElementRef<HTMLElement>>('tituloRecebimento');

  protected readonly saldos = signal<ReadonlyMap<number, Saldo>>(new Map());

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

  constructor() {
    // The button that had focus disappears, so focus moves to the payment step
    effect(() => this.tituloRecebimento()?.nativeElement.focus());
  }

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
    this.descartarSaldos();
    const inicio = paraIsoSP(this.semanaInicio(), '00:00');
    const fim = paraIsoSP(somarDias(this.semanaInicio(), 7), '00:00');
    this.loadSubscription = this.service
      .listarPorPeriodo(inicio, fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (lista) => {
          this.agendamentos.set(lista);
          this.carregarSaldosDoDia();
        },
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
    this.recebimento.set(null);
    this.carregarSaldosDoDia();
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

  protected pedirCancelamento(id: number): void {
    this.actionError.set(null);
    this.success.set(null);
    this.cancelandoId.set(id);
  }

  protected fecharCancelamento(): void {
    this.cancelandoId.set(null);
  }

  protected registrarRecebimento(id: number): void {
    this.success.set(null);
    this.recebimento.set({ id, formulario: true });
  }

  /** Closes the prompt or the form; nothing is saved. */
  protected fecharRecebimento(): void {
    const etapa = this.recebimento();
    if (!etapa) return;
    this.recebimento.set(null);
    // A failed attempt may still have reached the server, so the balance is read again
    if (etapa.formulario) this.carregarSaldo(etapa.id, true);
    afterNextRender(() => document.getElementById(`receber-${etapa.id}`)?.focus(), {
      injector: this.injector,
    });
  }

  private carregarSaldosDoDia(): void {
    for (const item of this.doDia()) {
      if (item.status === 'CONCLUIDO' && !this.saldos().has(item.id)) this.carregarSaldo(item.id);
    }
  }

  /** `manterAtual` refreshes without hiding the values already on screen. */
  protected carregarSaldo(id: number, manterAtual = false): void {
    const agendamento = this.agendamentos().find((a) => a.id === id);
    if (!agendamento) return;
    this.consultasDeSaldo.get(id)?.unsubscribe();
    if (!manterAtual || this.saldos().get(id)?.estado !== 'ok') {
      this.definirSaldo(id, { estado: 'carregando' });
    }
    this.consultasDeSaldo.set(
      id,
      this.service
        .receitasEstornaveis(id)
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: (receitas) => {
            const recebido = recebidoLiquido(receitas);
            const restante = saldoRestante(agendamento.precoTotal, recebido);
            this.definirSaldo(id, { estado: 'ok', recebido, restante });
          },
          error: (error: unknown) => {
            this.definirSaldo(id, { estado: 'erro', mensagem: mensagemDeErro(error, 'carregar') });
            this.tratarSessaoExpirada(error);
          },
        }),
    );
  }

  protected quitado(id: number): boolean {
    const saldo = this.saldos().get(id);
    return saldo?.estado === 'ok' && saldo.restante === 0;
  }

  private definirSaldo(id: number, saldo: Saldo): void {
    this.saldos.update((mapa) => new Map(mapa).set(id, saldo));
  }

  private descartarSaldos(): void {
    this.consultasDeSaldo.forEach((consulta) => consulta.unsubscribe());
    this.consultasDeSaldo.clear();
    this.saldos.set(new Map());
  }

  protected aoReceber(lancamento: Lancamento): void {
    const id = this.recebimento()?.id;
    this.recebimento.set(null);
    this.actionError.set(null);
    this.success.set(
      lancamento.status === 'PAGO'
        ? 'Recebimento registrado com sucesso.'
        : 'Recebimento pendente registrado com sucesso.',
    );
    if (id === undefined) return;
    this.carregarSaldo(id);
    // Silent refresh: a failure here must not hide that the payment was saved
    this.service
      .buscar(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (atualizado) => this.substituir(atualizado),
        error: (error: unknown) => this.tratarSessaoExpirada(error),
      });
  }

  private substituir(atualizado: Agendamento): void {
    this.agendamentos.update((lista) =>
      lista.map((item) => (item.id === atualizado.id ? atualizado : item)),
    );
  }

  protected confirmar(agendamento: Agendamento): void {
    this.alterarStatus(agendamento, 'CONFIRMADO');
  }

  protected concluir(agendamento: Agendamento): void {
    this.alterarStatus(agendamento, 'CONCLUIDO');
  }

  /** The appointment was cancelled (with its refunds) by the atomic endpoint. */
  protected aoCancelar(resposta: AgendamentoCancelamentoResponse): void {
    const atualizado = resposta.agendamento;
    this.agendamentos.update((lista) => lista.map((item) => (item.id === atualizado.id ? atualizado : item)));
    this.fecharCancelamento();
    const partes = ['Agendamento cancelado.'];
    const estornos = resposta.estornos.length;
    const pendentes = resposta.receitasPendentesCanceladas.length;
    if (estornos > 0) partes.push(estornos === 1 ? '1 estorno registrado.' : `${estornos} estornos registrados.`);
    if (pendentes > 0)
      partes.push(pendentes === 1 ? '1 receita pendente cancelada.' : `${pendentes} receitas pendentes canceladas.`);
    this.actionError.set(null);
    this.success.set(partes.join(' '));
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
          this.substituir(atualizado);
          this.fecharCancelamento();
          this.success.set(SUCESSO[status] ?? null);
          if (status === 'CONCLUIDO') {
            this.recebimento.set({ id: atualizado.id, formulario: false });
            this.carregarSaldo(atualizado.id);
          }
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
    this.recebimento.set(null);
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
