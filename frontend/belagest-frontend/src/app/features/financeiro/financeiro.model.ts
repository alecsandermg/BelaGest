/** Shapes of the /api/lancamentos report endpoints. BigDecimal fields arrive as JSON numbers; dates as YYYY-MM-DD. */

export type TipoCategoria = 'RECEITA' | 'DESPESA';
export type TipoLancamento = 'RECEITA' | 'DESPESA' | 'ESTORNO';
export type StatusLancamento = 'PENDENTE' | 'PAGO' | 'CANCELADO';
export type FormaPagamento = 'PIX' | 'DINHEIRO' | 'CARTAO_DEBITO' | 'CARTAO_CREDITO' | 'TRANSFERENCIA';

/** Situation of a pending entry relative to today (backend `Vencimento`). */
export type Vencimento = 'VENCIDO' | 'HOJE' | 'FUTURO';

/**
 * Paid amounts cover the period; `aReceberPendente`/`aPagarPendente` (and the overdue ones)
 * are the outstanding balance today, regardless of the period.
 * `receitaBruta` does not subtract refunds, and `estornos` are not part of the expenses.
 */
export interface ResumoFinanceiro {
  inicio: string;
  fim: string;
  receitaBruta: number;
  despesasOperacionais: number;
  estornos: number;
  resultadoLiquido: number;
  aReceberPendente: number;
  aPagarPendente: number;
  aReceberVencido: number;
  aPagarVencido: number;
}

/** `estornos` only exists on RECEITA categories (refunds of that category's revenues). */
export interface CategoriaRelatorio {
  categoriaId: number;
  categoriaNome: string;
  tipo: TipoCategoria;
  totalPago: number;
  estornos: number;
  resultado: number;
}

export interface RelatorioCategorias {
  inicio: string;
  fim: string;
  categorias: CategoriaRelatorio[];
}

export interface Lancamento {
  id: number;
  tipo: TipoLancamento;
  status: StatusLancamento;
  categoriaId: number;
  categoriaNome: string;
  agendamentoId: number | null;
  clienteId: number | null;
  clienteNome: string | null;
  descricao: string;
  valor: number;
  dataVencimento: string | null;
  dataPagamento: string | null;
  formaPagamento: FormaPagamento | null;
  motivoCancelamento: string | null;
  dataCancelamento: string | null;
  observacoes: string | null;
  dataCriacao: string;
  dataAtualizacao: string;
  origemId: number | null;
  corrigeId: number | null;
  despesaRecorrenteId: number | null;
  competencia: string | null;
}

/** `pagina` is zero-based. */
export interface Pagina<T> {
  conteudo: T[];
  pagina: number;
  tamanho: number;
  totalElementos: number;
  totalPaginas: number;
}

export interface FiltroPendentes {
  vencimento?: Vencimento;
  categoriaId?: number;
  /** Only supported by /a-receber. */
  clienteId?: number;
  pagina?: number;
  tamanho?: number;
}
