import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, Subscription } from 'rxjs';
import { formatarDataCivil, formatarDataHoraSP } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { EstornoPainel, ModoEstorno } from '../estorno-painel/estorno-painel';
import { Lancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import {
  ehPendente,
  FORMA_ROTULOS,
  HistoricoLancamento,
  STATUS_ROTULOS,
  STATUS_SIMBOLOS,
  TIPO_ROTULOS,
  TIPO_SIMBOLOS,
} from '../lancamento.model';
import { LancamentoService, mensagemDeErroLancamento } from '../lancamento.service';
import { descreverEvento } from './historico-eventos';

@Component({
  selector: 'app-lancamento-detail',
  imports: [RouterLink, EstornoPainel],
  templateUrl: './lancamento-detail.html',
  styleUrl: './lancamento-detail.scss',
})
export class LancamentoDetail implements OnInit {
  private readonly service = inject(LancamentoService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private id = 0;
  private redirecionando = false;
  private estornosSubscription?: Subscription;

  protected readonly formatarMoeda = formatarMoeda;
  protected readonly formatarData = formatarDataCivil;
  protected readonly formatarDataHora = formatarDataHoraSP;
  protected readonly tipoRotulos = TIPO_ROTULOS;
  protected readonly tipoSimbolos = TIPO_SIMBOLOS;
  protected readonly statusRotulos = STATUS_ROTULOS;
  protected readonly statusSimbolos = STATUS_SIMBOLOS;
  protected readonly formaRotulos = FORMA_ROTULOS;
  protected readonly ehPendente = ehPendente;

  protected readonly mensagem = signal<string | null>(null);
  protected readonly lancamento = signal<Lancamento | null>(null);
  protected readonly loading = signal(true);
  protected readonly erro = signal<string | null>(null);

  private readonly historico = signal<HistoricoLancamento[]>([]);
  protected readonly historicoLoading = signal(true);
  protected readonly historicoErro = signal<string | null>(null);
  protected readonly eventos = computed(() =>
    this.historico().map((e) => descreverEvento(e, formatarDataHoraSP)),
  );

  // ---------- Estornos (receitas pagas) e correção (estornos) ----------

  protected readonly estornos = signal<Lancamento[]>([]);
  protected readonly estornosCompleto = signal(true);
  protected readonly estornosLoading = signal(false);
  protected readonly estornosErro = signal<string | null>(null);
  protected readonly painel = signal<ModoEstorno | null>(null);

  protected readonly ehReceitaPaga = computed(() => {
    const l = this.lancamento();
    return !!l && l.tipo === 'RECEITA' && l.status === 'PAGO';
  });
  protected readonly ehEstorno = computed(() => this.lancamento()?.tipo === 'ESTORNO');
  protected readonly totalEstornado = computed(
    () => Math.round(this.estornos().reduce((acc, e) => acc + Math.round(e.valor * 100), 0)) / 100,
  );
  /** Null when the refunds could not be read completely: the backend then validates the limit. */
  protected readonly restante = computed<number | null>(() => {
    const l = this.lancamento();
    if (!l || !this.estornosCompleto() || this.estornosErro()) return null;
    return Math.round((l.valor - this.totalEstornado()) * 100) / 100;
  });

  ngOnInit(): void {
    // The component is reused when navigating between entries (e.g. revenue → its refund)
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      this.id = Number(params.get('id'));
      const estado = this.router.currentNavigation()?.extras.state ?? history.state;
      this.mensagem.set((estado as { mensagem?: string } | null)?.mensagem ?? null);
      this.painel.set(null);
      this.lancamento.set(null);
      this.estornos.set([]);
      this.carregar();
      this.carregarHistorico();
    });
  }

  protected carregar(): void {
    this.loading.set(true);
    this.erro.set(null);
    this.service
      .buscar(this.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (l) => {
          this.lancamento.set(l);
          if (l.tipo === 'RECEITA' && l.status === 'PAGO') this.carregarEstornos();
        },
        error: (error: unknown) => {
          this.erro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected carregarHistorico(): void {
    this.historicoLoading.set(true);
    this.historicoErro.set(null);
    this.service
      .historico(this.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.historicoLoading.set(false)),
      )
      .subscribe({
        next: (h) => this.historico.set(h),
        error: (error: unknown) => {
          this.historico.set([]);
          this.historicoErro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected carregarEstornos(): void {
    this.estornosSubscription?.unsubscribe();
    this.estornosLoading.set(true);
    this.estornosErro.set(null);
    this.estornosSubscription = this.service
      .estornosDe(this.id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.estornosLoading.set(false)),
      )
      .subscribe({
        next: (r) => {
          this.estornos.set(r.estornos);
          this.estornosCompleto.set(r.completo);
        },
        error: (error: unknown) => {
          this.estornosErro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected abrirPainel(modo: ModoEstorno): void {
    this.mensagem.set(null);
    this.painel.set(modo);
  }

  protected fecharPainel(): void {
    this.painel.set(null);
  }

  /** Shows the created refund (or compensating revenue) as an entry of its own. */
  protected aoRegistrar(criado: Lancamento): void {
    const modo = this.painel();
    void this.router.navigate(['/financeiro/lancamentos', criado.id], {
      state: {
        mensagem:
          modo === 'correcao'
            ? 'Correção registrada: foi criada uma receita compensatória.'
            : 'Estorno registrado com sucesso.',
      },
    });
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
