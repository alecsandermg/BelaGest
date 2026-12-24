import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { finalize, Subscription } from 'rxjs';
import { ehDataCivil, formatarDataCivil, hojeSP } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { ClienteService } from '../../clientes/cliente.service';
import { Cliente } from '../../clientes/cliente.model';
import { Lancamento, Pagina, StatusLancamento, TipoLancamento } from '../financeiro.model';
import { formatarMoeda } from '../financeiro-periodo';
import {
  CAMPOS_ORDENACAO,
  CampoOrdenacao,
  CategoriaFinanceira,
  DirecaoOrdenacao,
  ehPendente,
  FiltroLancamentos,
  FORMA_ROTULOS,
  STATUS_ROTULOS,
  STATUS_SIMBOLOS,
  TIPO_ROTULOS,
  TIPO_SIMBOLOS,
} from '../lancamento.model';
import { LancamentoService, mensagemDeErroLancamento } from '../lancamento.service';
import { PagamentoPainel } from '../pagamento-painel/pagamento-painel';

export const TAMANHO_PAGINA = 20;

type AcaoAberta = { tipo: 'pagar' | 'cancelar'; id: number } | null;

const numero = (valor: string): number | undefined => (valor === '' ? undefined : Number(valor));

@Component({
  selector: 'app-lancamentos-list',
  imports: [ReactiveFormsModule, RouterLink, PagamentoPainel],
  templateUrl: './lancamentos-list.html',
  styleUrl: './lancamentos-list.scss',
})
export class LancamentosList implements OnInit {
  private readonly service = inject(LancamentoService);
  private readonly clienteService = inject(ClienteService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private subscription?: Subscription;
  private ultimaChave = '';
  private redirecionando = false;

  protected readonly tipos = Object.entries(TIPO_ROTULOS) as [TipoLancamento, string][];
  protected readonly statuses = Object.entries(STATUS_ROTULOS) as [StatusLancamento, string][];
  protected readonly camposOrdenacao = CAMPOS_ORDENACAO;
  protected readonly formatarMoeda = formatarMoeda;
  protected readonly formatarData = formatarDataCivil;
  protected readonly tipoRotulos = TIPO_ROTULOS;
  protected readonly tipoSimbolos = TIPO_SIMBOLOS;
  protected readonly statusRotulos = STATUS_ROTULOS;
  protected readonly statusSimbolos = STATUS_SIMBOLOS;
  protected readonly formaRotulos = FORMA_ROTULOS;
  protected readonly ehPendente = ehPendente;
  protected readonly hoje = hojeSP();

  protected readonly filtros = new FormGroup({
    tipo: new FormControl('', { nonNullable: true }),
    status: new FormControl('', { nonNullable: true }),
    categoriaId: new FormControl('', { nonNullable: true }),
    clienteId: new FormControl('', { nonNullable: true }),
    agendamentoId: new FormControl('', { nonNullable: true }),
    vencimentoInicio: new FormControl('', { nonNullable: true }),
    vencimentoFim: new FormControl('', { nonNullable: true }),
    pagamentoInicio: new FormControl('', { nonNullable: true }),
    pagamentoFim: new FormControl('', { nonNullable: true }),
    ordenarPor: new FormControl('', { nonNullable: true }),
    direcao: new FormControl('asc', { nonNullable: true }),
  });
  protected readonly erroFiltros = signal<string | null>(null);

  protected readonly categorias = signal<CategoriaFinanceira[]>([]);
  protected readonly clientes = signal<Cliente[]>([]);
  protected readonly referenciasErro = signal(false);

  private readonly aplicados = signal<FiltroLancamentos>({});
  /** Zero-based, like the backend. */
  protected readonly pagina = signal(0);
  protected readonly resultado = signal<Pagina<Lancamento> | null>(null);
  protected readonly loading = signal(true);
  protected readonly erro = signal<string | null>(null);
  protected readonly temFiltros = computed(() => Object.keys(this.aplicados()).length > 0);
  protected readonly numeroDaPagina = computed(() => this.pagina() + 1);
  protected readonly totalPaginas = computed(() => this.resultado()?.totalPaginas ?? 0);
  protected readonly temAnterior = computed(() => this.pagina() > 0);
  protected readonly temProxima = computed(() => this.pagina() + 1 < this.totalPaginas());

  protected readonly mensagem = signal<string | null>(null);
  protected readonly acao = signal<AcaoAberta>(null);
  protected readonly processandoId = signal<number | null>(null);
  protected readonly erroAcao = signal<string | null>(null);
  protected readonly motivo = new FormControl('', { nonNullable: true });

  ngOnInit(): void {
    this.carregarReferencias();
    this.carregar();
  }

  private carregarReferencias(): void {
    this.referenciasErro.set(false);
    this.service
      .categorias(undefined, true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => this.categorias.set(c),
        error: () => this.referenciasErro.set(true),
      });
    this.clienteService
      .listar()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (c) => this.clientes.set(c),
        error: () => this.referenciasErro.set(true),
      });
  }

  /** Applies the filter form: validates ranges, resets to the first page, skips unchanged filters. */
  protected aplicarFiltros(): void {
    const v = this.filtros.getRawValue();
    const erro =
      this.erroIntervalo('vencimento', v.vencimentoInicio, v.vencimentoFim) ??
      this.erroIntervalo('pagamento', v.pagamentoInicio, v.pagamentoFim);
    this.erroFiltros.set(erro);
    if (erro) return;

    const filtro: FiltroLancamentos = {};
    if (v.tipo) filtro.tipo = v.tipo as TipoLancamento;
    if (v.status) filtro.status = v.status as StatusLancamento;
    if (v.categoriaId) filtro.categoriaId = numero(v.categoriaId);
    if (v.clienteId) filtro.clienteId = numero(v.clienteId);
    if (v.agendamentoId) filtro.agendamentoId = numero(v.agendamentoId);
    if (v.vencimentoInicio) filtro.vencimentoInicio = v.vencimentoInicio;
    if (v.vencimentoFim) filtro.vencimentoFim = v.vencimentoFim;
    if (v.pagamentoInicio) filtro.pagamentoInicio = v.pagamentoInicio;
    if (v.pagamentoFim) filtro.pagamentoFim = v.pagamentoFim;
    if (v.ordenarPor) {
      filtro.ordenarPor = v.ordenarPor as CampoOrdenacao;
      filtro.direcao = v.direcao as DirecaoOrdenacao;
    }
    this.aplicados.set(filtro);
    this.pagina.set(0);
    this.carregar();
  }

  protected limparFiltros(): void {
    this.filtros.reset();
    this.erroFiltros.set(null);
    this.aplicarFiltros();
  }

  protected irParaPagina(pagina: number): void {
    if (pagina < 0 || pagina === this.pagina()) return;
    this.pagina.set(pagina);
    this.carregar();
  }

  protected atualizar(): void {
    this.carregar(true);
  }

  /** Skips the request when nothing changed since the last one, unless a refresh is forced. */
  protected carregar(forcar = false): void {
    const filtro: FiltroLancamentos = {
      ...this.aplicados(),
      pagina: this.pagina(),
      tamanho: TAMANHO_PAGINA,
    };
    const chave = JSON.stringify(filtro);
    if (!forcar && chave === this.ultimaChave && !this.erro()) return;
    this.ultimaChave = chave;

    this.subscription?.unsubscribe();
    this.loading.set(true);
    this.erro.set(null);
    this.subscription = this.service
      .listar(filtro)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (r) => this.resultado.set(r),
        error: (error: unknown) => {
          this.resultado.set(null);
          this.erro.set(mensagemDeErroLancamento(error, 'carregar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  // ---------- Pagamento ----------

  protected abrirPagamento(l: Lancamento): void {
    this.mensagem.set(null);
    this.erroAcao.set(null);
    this.acao.set({ tipo: 'pagar', id: l.id });
  }

  protected aoPagar(): void {
    this.acao.set(null);
    this.mensagem.set('Pagamento registrado com sucesso.');
    this.carregar(true);
  }

  // ---------- Cancelamento ----------

  protected abrirCancelamento(l: Lancamento): void {
    this.mensagem.set(null);
    this.erroAcao.set(null);
    this.motivo.reset('');
    this.acao.set({ tipo: 'cancelar', id: l.id });
  }

  protected confirmarCancelamento(l: Lancamento): void {
    if (this.processandoId() !== null) return;
    this.erroAcao.set(null);
    const motivo = this.motivo.value.trim();
    this.processandoId.set(l.id);
    this.service
      .cancelar(l.id, motivo || undefined)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.processandoId.set(null)),
      )
      .subscribe({
        next: () => {
          this.acao.set(null);
          this.mensagem.set('Lançamento cancelado.');
          this.carregar(true);
        },
        error: (error: unknown) => {
          this.erroAcao.set(mensagemDeErroLancamento(error, 'cancelar'));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected fecharAcao(): void {
    if (this.processandoId() !== null) return;
    this.acao.set(null);
    this.erroAcao.set(null);
  }

  private erroIntervalo(nome: string, inicio: string, fim: string): string | null {
    if ((inicio && !ehDataCivil(inicio)) || (fim && !ehDataCivil(fim)))
      return `Informe datas válidas no período de ${nome}.`;
    if (inicio && fim && inicio > fim)
      return `No período de ${nome}, a data inicial deve ser anterior ou igual à final.`;
    return null;
  }

  // The interceptor has already cleared the session; send the user back to where they were.
  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
