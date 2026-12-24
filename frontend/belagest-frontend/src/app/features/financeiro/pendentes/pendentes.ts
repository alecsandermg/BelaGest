import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, Observable, Subscription } from 'rxjs';
import { formatarDataCivil, hojeSP } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import { Cliente } from '../../clientes/cliente.model';
import { ClienteService } from '../../clientes/cliente.service';
import { FiltroPendentes, Lancamento, Pagina, ResumoFinanceiro, Vencimento } from '../financeiro.model';
import { formatarMoeda, mesAtual } from '../financeiro-periodo';
import { FinanceiroService } from '../financeiro.service';
import { CategoriaFinanceira, FORMA_ROTULOS } from '../lancamento.model';
import { LancamentoService, mensagemDeErroLancamento } from '../lancamento.service';
import { PagamentoPainel } from '../pagamento-painel/pagamento-painel';

export const TAMANHO_PAGINA_PENDENTES = 20;

type Tipo = 'RECEITA' | 'DESPESA';

interface Aba {
  valor: Vencimento | null;
  rotulo: string;
}

const ABAS: Aba[] = [
  { valor: null, rotulo: 'Todas' },
  { valor: 'VENCIDO', rotulo: 'Vencidas' },
  { valor: 'HOJE', rotulo: 'Vencem hoje' },
  { valor: 'FUTURO', rotulo: 'Futuras' },
];

const TEXTOS: Record<
  Tipo,
  { titulo: string; subtitulo: string; total: string; vencido: string; vazio: string; pagar: string }
> = {
  RECEITA: {
    titulo: 'Contas a receber',
    subtitulo: 'Receitas pendentes de recebimento',
    total: 'Total a receber',
    vencido: 'Vencido a receber',
    vazio: 'Nenhuma conta a receber',
    pagar: 'Registrar recebimento',
  },
  DESPESA: {
    titulo: 'Contas a pagar',
    subtitulo: 'Despesas pendentes de pagamento',
    total: 'Total a pagar',
    vencido: 'Vencido a pagar',
    vazio: 'Nenhuma conta a pagar',
    pagar: 'Registrar pagamento',
  },
};

/** Receivables (tipo RECEITA) or payables (tipo DESPESA): pending entries by due situation. */
@Component({
  selector: 'app-pendentes',
  imports: [ReactiveFormsModule, RouterLink, PagamentoPainel],
  templateUrl: './pendentes.html',
  styleUrl: './pendentes.scss',
})
export class Pendentes implements OnInit {
  private readonly financeiro = inject(FinanceiroService);
  private readonly lancamentos = inject(LancamentoService);
  private readonly clienteService = inject(ClienteService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private subscription?: Subscription;
  private resumoSubscription?: Subscription;
  private ultimaChave = '';
  private redirecionando = false;

  protected readonly tipo: Tipo = this.route.snapshot.data['tipo'] === 'DESPESA' ? 'DESPESA' : 'RECEITA';
  protected readonly textos = TEXTOS[this.tipo];
  protected readonly abas = ABAS;
  protected readonly formatarMoeda = formatarMoeda;
  protected readonly formatarData = formatarDataCivil;
  protected readonly formaRotulos = FORMA_ROTULOS;
  protected readonly hoje = hojeSP();

  protected readonly aba = signal<Vencimento | null>(null);
  protected readonly categoria = new FormControl('', { nonNullable: true });
  protected readonly cliente = new FormControl('', { nonNullable: true });
  protected readonly categorias = signal<CategoriaFinanceira[]>([]);
  protected readonly clientes = signal<Cliente[]>([]);

  protected readonly pagina = signal(0);
  protected readonly resultado = signal<Pagina<Lancamento> | null>(null);
  protected readonly loading = signal(true);
  protected readonly erro = signal<string | null>(null);
  protected readonly totalPaginas = computed(() => this.resultado()?.totalPaginas ?? 0);
  protected readonly temAnterior = computed(() => this.pagina() > 0);
  protected readonly temProxima = computed(() => this.pagina() + 1 < this.totalPaginas());

  protected readonly resumo = signal<ResumoFinanceiro | null>(null);
  protected readonly resumoErro = signal(false);
  protected readonly totalEmAberto = computed(() => {
    const r = this.resumo();
    return r ? (this.tipo === 'RECEITA' ? r.aReceberPendente : r.aPagarPendente) : null;
  });
  protected readonly totalVencido = computed(() => {
    const r = this.resumo();
    return r ? (this.tipo === 'RECEITA' ? r.aReceberVencido : r.aPagarVencido) : null;
  });

  protected readonly pagandoId = signal<number | null>(null);
  protected readonly mensagem = signal<string | null>(null);

  ngOnInit(): void {
    this.lancamentos
      .categorias(this.tipo, true)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (c) => this.categorias.set(c), error: () => undefined });
    if (this.tipo === 'RECEITA') {
      this.clienteService
        .listar()
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({ next: (c) => this.clientes.set(c), error: () => undefined });
    }
    this.carregarResumo();
    this.carregar();
  }

  protected selecionarAba(aba: Vencimento | null): void {
    if (aba === this.aba()) return;
    this.aba.set(aba);
    this.pagina.set(0);
    this.pagandoId.set(null);
    this.carregar();
  }

  protected filtrar(): void {
    this.pagina.set(0);
    this.pagandoId.set(null);
    this.carregar();
  }

  protected limparFiltros(): void {
    this.categoria.reset('');
    this.cliente.reset('');
    this.filtrar();
  }

  protected irParaPagina(pagina: number): void {
    if (pagina < 0 || pagina === this.pagina()) return;
    this.pagina.set(pagina);
    this.pagandoId.set(null);
    this.carregar();
  }

  protected atualizar(): void {
    this.carregarResumo();
    this.carregar(true);
  }

  /** Skips the request when nothing changed since the last one, unless a refresh is forced. */
  protected carregar(forcar = false): void {
    const filtro: FiltroPendentes = {
      pagina: this.pagina(),
      tamanho: TAMANHO_PAGINA_PENDENTES,
    };
    const aba = this.aba();
    if (aba) filtro.vencimento = aba;
    if (this.categoria.value) filtro.categoriaId = Number(this.categoria.value);
    if (this.tipo === 'RECEITA' && this.cliente.value) filtro.clienteId = Number(this.cliente.value);

    const chave = JSON.stringify(filtro);
    if (!forcar && chave === this.ultimaChave && !this.erro()) return;
    this.ultimaChave = chave;

    this.subscription?.unsubscribe();
    this.loading.set(true);
    this.erro.set(null);
    const consulta: Observable<Pagina<Lancamento>> =
      this.tipo === 'RECEITA' ? this.financeiro.aReceber(filtro) : this.financeiro.aPagar(filtro);
    this.subscription = consulta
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

  /** Totals come from the backend summary (outstanding balance today), never summed from pages. */
  private carregarResumo(): void {
    this.resumoSubscription?.unsubscribe();
    this.resumoErro.set(false);
    const periodo = mesAtual();
    this.resumoSubscription = this.financeiro
      .resumo(periodo.inicio, periodo.fim)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (r) => this.resumo.set(r),
        error: () => {
          this.resumo.set(null);
          this.resumoErro.set(true);
        },
      });
  }

  protected abrirPagamento(l: Lancamento): void {
    this.mensagem.set(null);
    this.pagandoId.set(l.id);
  }

  protected fecharPagamento(): void {
    this.pagandoId.set(null);
  }

  protected aoPagar(): void {
    this.pagandoId.set(null);
    this.mensagem.set(this.tipo === 'RECEITA' ? 'Recebimento registrado com sucesso.' : 'Pagamento registrado com sucesso.');
    this.carregarResumo();
    this.carregar(true);
  }

  /** Due situation in words and a symbol, so it never depends on color alone. */
  protected situacao(l: Lancamento): { rotulo: string; simbolo: string; classe: string } {
    const venc = l.dataVencimento;
    if (!venc) return { rotulo: 'Sem vencimento', simbolo: '—', classe: 'sem' };
    if (venc < this.hoje) return { rotulo: 'Vencido', simbolo: '⚠', classe: 'vencido' };
    if (venc === this.hoje) return { rotulo: 'Vence hoje', simbolo: '●', classe: 'hoje' };
    return { rotulo: 'A vencer', simbolo: '◷', classe: 'futuro' };
  }

  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
