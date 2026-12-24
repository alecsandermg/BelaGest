import { Component, computed, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { finalize, forkJoin, map, Observable, Subscription } from 'rxjs';
import { formatarDataCivil } from '../../agendamentos/agendamento-datas';
import { naoAutorizado } from '../../agendamentos/agendamento.service';
import {
  CategoriaRelatorio,
  Lancamento,
  Pagina,
  ResumoFinanceiro,
  Vencimento,
} from '../financeiro.model';
import { FinanceiroService, mensagemDeErroFinanceiro } from '../financeiro.service';
import { formatarMoeda, mesAtual, validarPeriodo } from '../financeiro-periodo';

/** Largest page the backend accepts: lets a bucket's total be summed when it fits in one page. */
const TAMANHO_PAGINA = 100;

const VENCIMENTOS: { chave: Vencimento; rotulo: string }[] = [
  { chave: 'VENCIDO', rotulo: 'Vencidas' },
  { chave: 'HOJE', rotulo: 'Vencem hoje' },
  { chave: 'FUTURO', rotulo: 'Futuras' },
];

interface Cartao {
  id: string;
  rotulo: string;
  ajuda: string;
  valor: number | null;
  /** Extra text so that the sign of the result is not conveyed by color alone. */
  situacao?: string;
  destaque?: boolean;
}

interface LinhaCategoria {
  id: string;
  nome: string;
  valor: number;
  /** Bar width (0-100) relative to the largest value of the group. */
  percentual: number;
  detalhe: string | null;
}

interface GrupoCategorias {
  id: string;
  titulo: string;
  linhas: LinhaCategoria[];
}

interface LinhaPendencia {
  rotulo: string;
  quantidade: number;
  /** Null when the bucket holds more entries than one page, so a sum would be partial. */
  total: number | null;
}

interface GrupoPendencias {
  id: 'receber' | 'pagar';
  titulo: string;
  caminho: string;
  linhaDoLink: string;
  linhas: LinhaPendencia[];
}

const somar = (itens: Lancamento[]): number =>
  itens.reduce((acc, l) => acc + Math.round(l.valor * 100), 0) / 100;

const resumirBucket = (pagina: Pagina<Lancamento>): { quantidade: number; total: number | null } => ({
  quantidade: pagina.totalElementos,
  total: pagina.totalElementos > pagina.conteudo.length ? null : somar(pagina.conteudo),
});

const percentuais = (valores: number[]): number[] => {
  const maximo = Math.max(...valores, 0);
  return valores.map((v) => (maximo > 0 ? Math.max((v / maximo) * 100, 2) : 0));
};

function montarGrupo(
  id: string,
  titulo: string,
  itens: CategoriaRelatorio[],
  valorDe: (c: CategoriaRelatorio) => number,
  detalheDe: (c: CategoriaRelatorio) => string | null,
): GrupoCategorias {
  const valores = itens.map(valorDe);
  const barras = percentuais(valores);
  return {
    id,
    titulo,
    linhas: itens.map((c, i) => ({
      id: `${id}-${c.categoriaId}`,
      nome: c.categoriaNome,
      valor: valores[i],
      percentual: barras[i],
      detalhe: detalheDe(c),
    })),
  };
}

@Component({
  selector: 'app-financeiro-visao-geral',
  imports: [RouterLink],
  templateUrl: './visao-geral.html',
  styleUrl: './visao-geral.scss',
})
export class VisaoGeral implements OnInit {
  private readonly service = inject(FinanceiroService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private resumoSubscription?: Subscription;
  private categoriasSubscription?: Subscription;
  private pendenciasSubscription?: Subscription;
  private ultimoPeriodo = '';
  private redirecionando = false;

  protected readonly inicio = signal('');
  protected readonly fim = signal('');
  protected readonly erroPeriodo = computed(() => validarPeriodo(this.inicio(), this.fim()));
  /** Period of the data on screen (what was last requested). */
  protected readonly periodoExibido = signal('');

  protected readonly resumo = signal<ResumoFinanceiro | null>(null);
  protected readonly resumoLoading = signal(true);
  protected readonly resumoError = signal<string | null>(null);

  protected readonly categorias = signal<CategoriaRelatorio[]>([]);
  protected readonly categoriasLoading = signal(true);
  protected readonly categoriasError = signal<string | null>(null);

  protected readonly pendencias = signal<GrupoPendencias[]>([]);
  /**
   * Overdue totals come from the backend summary (exact, regardless of page size). The other
   * buckets only show an amount when every entry fits in the page that was read.
   */
  protected readonly pendenciasExibidas = computed<GrupoPendencias[]>(() => {
    const r = this.resumo();
    return this.pendencias().map((grupo) => ({
      ...grupo,
      linhas: grupo.linhas.map((linha) => {
        if (linha.rotulo !== 'Vencidas' || !r || linha.quantidade === 0) return linha;
        return { ...linha, total: grupo.id === 'receber' ? r.aReceberVencido : r.aPagarVencido };
      }),
    }));
  });
  protected readonly pendenciasLoading = signal(true);
  protected readonly pendenciasError = signal<string | null>(null);

  protected readonly formatarMoeda = formatarMoeda;

  protected readonly cartoes = computed<Cartao[]>(() => {
    const r = this.resumo();
    return [
      {
        id: 'receita-bruta',
        rotulo: 'Faturamento bruto',
        ajuda: 'Receitas pagas no período, sem descontar estornos',
        valor: r?.receitaBruta ?? null,
      },
      {
        id: 'despesas',
        rotulo: 'Despesas operacionais',
        ajuda: 'Despesas pagas no período',
        valor: r?.despesasOperacionais ?? null,
      },
      {
        id: 'estornos',
        rotulo: 'Estornos',
        ajuda: 'Devoluções de receitas, pagas no período',
        valor: r?.estornos ?? null,
      },
      {
        id: 'resultado',
        rotulo: 'Resultado líquido',
        ajuda: 'Faturamento bruto − despesas − estornos',
        valor: r?.resultadoLiquido ?? null,
        situacao: r ? (r.resultadoLiquido < 0 ? 'Resultado negativo' : 'Resultado positivo ou zerado') : undefined,
        destaque: true,
      },
      {
        id: 'a-receber',
        rotulo: 'Contas a receber',
        ajuda: 'Saldo em aberto hoje, independente do período',
        valor: r?.aReceberPendente ?? null,
      },
      {
        id: 'a-pagar',
        rotulo: 'Contas a pagar',
        ajuda: 'Saldo em aberto hoje, independente do período',
        valor: r?.aPagarPendente ?? null,
      },
    ];
  });

  protected readonly gruposCategorias = computed<GrupoCategorias[]>(() => {
    const todas = this.categorias();
    const receitas = todas.filter((c) => c.tipo === 'RECEITA');
    const despesas = todas.filter((c) => c.tipo === 'DESPESA');
    // Refunds keep the category of the revenue they refund
    const estornos = receitas.filter((c) => c.estornos > 0);

    return [
      montarGrupo('receitas', 'Receitas', receitas, (c) => c.totalPago, (c) =>
        c.estornos > 0 ? `Resultado após estornos: ${formatarMoeda(c.resultado)}` : null,
      ),
      montarGrupo('despesas', 'Despesas operacionais', despesas, (c) => c.totalPago, () => null),
      montarGrupo(
        'estornos',
        'Estornos (categoria da receita original)',
        estornos,
        (c) => c.estornos,
        () => null,
      ),
    ].filter((g) => g.linhas.length > 0);
  });

  ngOnInit(): void {
    const periodo = mesAtual();
    this.inicio.set(periodo.inicio);
    this.fim.set(periodo.fim);
    this.aplicarPeriodo();
    this.carregarPendencias();
  }

  protected alterarInicio(event: Event): void {
    this.inicio.set((event.target as HTMLInputElement).value);
    this.aplicarPeriodo();
  }

  protected alterarFim(event: Event): void {
    this.fim.set((event.target as HTMLInputElement).value);
    this.aplicarPeriodo();
  }

  protected voltarAoMesAtual(): void {
    const periodo = mesAtual();
    this.inicio.set(periodo.inicio);
    this.fim.set(periodo.fim);
    this.aplicarPeriodo();
  }

  protected recarregarResumo(): void {
    this.carregarResumo(this.inicio(), this.fim());
  }

  protected recarregarCategorias(): void {
    this.carregarCategorias(this.inicio(), this.fim());
  }

  /** Loads the reports when the period is valid and differs from the one already requested. */
  private aplicarPeriodo(): void {
    if (this.erroPeriodo()) return;
    const inicio = this.inicio();
    const fim = this.fim();
    const chave = `${inicio}|${fim}`;
    if (chave === this.ultimoPeriodo) return;
    this.ultimoPeriodo = chave;
    this.periodoExibido.set(`${formatarDataCivil(inicio)} a ${formatarDataCivil(fim)}`);
    this.carregarResumo(inicio, fim);
    this.carregarCategorias(inicio, fim);
  }

  private carregarResumo(inicio: string, fim: string): void {
    this.resumoSubscription?.unsubscribe();
    this.resumoLoading.set(true);
    this.resumoError.set(null);
    this.resumoSubscription = this.service
      .resumo(inicio, fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.resumoLoading.set(false)),
      )
      .subscribe({
        next: (resumo) => this.resumo.set(resumo),
        error: (error: unknown) => {
          this.resumo.set(null);
          this.resumoError.set(mensagemDeErroFinanceiro(error));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  private carregarCategorias(inicio: string, fim: string): void {
    this.categoriasSubscription?.unsubscribe();
    this.categoriasLoading.set(true);
    this.categoriasError.set(null);
    this.categoriasSubscription = this.service
      .categorias(inicio, fim)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.categoriasLoading.set(false)),
      )
      .subscribe({
        next: (relatorio) => this.categorias.set(relatorio.categorias),
        error: (error: unknown) => {
          this.categorias.set([]);
          this.categoriasError.set(mensagemDeErroFinanceiro(error));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  /** Receivables and payables are the balance outstanding today: they do not depend on the period. */
  protected carregarPendencias(): void {
    this.pendenciasSubscription?.unsubscribe();
    this.pendenciasLoading.set(true);
    this.pendenciasError.set(null);

    const buckets = (
      consulta: (v: Vencimento) => Observable<Pagina<Lancamento>>,
    ): Observable<LinhaPendencia[]> =>
      forkJoin(VENCIMENTOS.map((v) => consulta(v.chave))).pipe(
        map((paginas) =>
          paginas.map((p, i) => ({ rotulo: VENCIMENTOS[i].rotulo, ...resumirBucket(p) })),
        ),
      );

    this.pendenciasSubscription = forkJoin([
      buckets((v) => this.service.aReceber({ vencimento: v, pagina: 0, tamanho: TAMANHO_PAGINA })),
      buckets((v) => this.service.aPagar({ vencimento: v, pagina: 0, tamanho: TAMANHO_PAGINA })),
    ])
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.pendenciasLoading.set(false)),
      )
      .subscribe({
        next: ([receber, pagar]) =>
          this.pendencias.set([
            {
              id: 'receber',
              titulo: 'Contas a receber',
              caminho: '/financeiro/a-receber',
              linhaDoLink: 'Ver contas a receber',
              linhas: receber,
            },
            {
              id: 'pagar',
              titulo: 'Contas a pagar',
              caminho: '/financeiro/a-pagar',
              linhaDoLink: 'Ver contas a pagar',
              linhas: pagar,
            },
          ]),
        error: (error: unknown) => {
          this.pendencias.set([]);
          this.pendenciasError.set(mensagemDeErroFinanceiro(error));
          this.tratarSessaoExpirada(error);
        },
      });
  }

  protected rotuloQuantidade(quantidade: number): string {
    return quantidade === 1 ? '1 lançamento' : `${quantidade} lançamentos`;
  }

  // The interceptor has already cleared the session; send the user back to where they were.
  private tratarSessaoExpirada(error: unknown): void {
    if (!naoAutorizado(error) || this.redirecionando) return;
    this.redirecionando = true;
    void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
  }
}
