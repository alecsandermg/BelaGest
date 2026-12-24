import { FormaPagamento, StatusLancamento, TipoCategoria, TipoLancamento } from './financeiro.model';

export const TIPO_ROTULOS: Record<TipoLancamento, string> = {
  RECEITA: 'Receita',
  DESPESA: 'Despesa',
  ESTORNO: 'Estorno',
};

/** Text marks next to the labels: type and status never depend on color alone. */
export const TIPO_SIMBOLOS: Record<TipoLancamento, string> = {
  RECEITA: '▲',
  DESPESA: '▼',
  ESTORNO: '↩',
};

export const STATUS_ROTULOS: Record<StatusLancamento, string> = {
  PENDENTE: 'Pendente',
  PAGO: 'Pago',
  CANCELADO: 'Cancelado',
};

export const STATUS_SIMBOLOS: Record<StatusLancamento, string> = {
  PENDENTE: '◔',
  PAGO: '✓',
  CANCELADO: '✕',
};

/** Exact backend enum values (FormaPagamento). */
export const FORMAS_PAGAMENTO: FormaPagamento[] = [
  'PIX',
  'DINHEIRO',
  'CARTAO_DEBITO',
  'CARTAO_CREDITO',
  'TRANSFERENCIA',
];

export const FORMA_ROTULOS: Record<FormaPagamento, string> = {
  PIX: 'Pix',
  DINHEIRO: 'Dinheiro',
  CARTAO_DEBITO: 'Cartão de débito',
  CARTAO_CREDITO: 'Cartão de crédito',
  TRANSFERENCIA: 'Transferência',
};

/** Mirrors CategoriaResponse. */
export interface CategoriaFinanceira {
  id: number;
  nome: string;
  tipo: TipoCategoria;
  ativa: boolean;
  dataCriacao: string;
  dataAtualizacao: string;
}

/** Whitelist accepted by the backend (`ORDENAVEIS`). */
export type CampoOrdenacao = 'id' | 'valor' | 'dataVencimento' | 'dataPagamento' | 'dataCriacao';
export type DirecaoOrdenacao = 'asc' | 'desc';

export const CAMPOS_ORDENACAO: { valor: CampoOrdenacao; rotulo: string }[] = [
  { valor: 'dataVencimento', rotulo: 'Vencimento' },
  { valor: 'dataPagamento', rotulo: 'Pagamento' },
  { valor: 'valor', rotulo: 'Valor' },
  { valor: 'dataCriacao', rotulo: 'Data de criação' },
  { valor: 'id', rotulo: 'Número' },
];

/** Query parameters of GET /api/lancamentos. `pagina` is zero-based. */
export interface FiltroLancamentos {
  tipo?: TipoLancamento;
  status?: StatusLancamento;
  categoriaId?: number;
  clienteId?: number;
  agendamentoId?: number;
  vencimentoInicio?: string;
  vencimentoFim?: string;
  pagamentoInicio?: string;
  pagamentoFim?: string;
  pagina?: number;
  tamanho?: number;
  ordenarPor?: CampoOrdenacao;
  direcao?: DirecaoOrdenacao;
}

/** Body of POST /api/lancamentos. Only RECEITA and DESPESA, created as PENDENTE or PAGO. */
export interface LancamentoRequest {
  tipo: 'RECEITA' | 'DESPESA';
  status: 'PENDENTE' | 'PAGO';
  categoriaId: number;
  descricao: string;
  valor: number;
  dataVencimento?: string;
  dataPagamento?: string;
  formaPagamento?: FormaPagamento;
  observacoes?: string;
  agendamentoId?: number;
  clienteId?: number;
}

/** Body of PUT /api/lancamentos/{id}: replaces every editable field of a pending entry. */
export interface LancamentoEdicaoRequest {
  descricao: string;
  valor: number;
  dataVencimento: string;
  categoriaId: number;
  observacoes: string | null;
  clienteId: number | null;
}

export interface PagamentoRequest {
  dataPagamento: string;
  formaPagamento: FormaPagamento;
}

/** Mirrors HistoricoResponse. `alteracoes` (edits only) maps field → {de, para}. */
export interface HistoricoLancamento {
  id: number;
  tipoEvento: string;
  statusAnterior: StatusLancamento | null;
  statusNovo: StatusLancamento | null;
  alteracoes: Record<string, { de: unknown; para: unknown }> | null;
  motivo: string | null;
  origem: string;
  dataAlteracao: string;
}

/** Body of POST /api/lancamentos/{id}/estornos: full or partial refund of a paid revenue. */
export interface EstornoRequest {
  valorEstorno: number;
  dataPagamentoEstorno: string;
  formaPagamentoEstorno: FormaPagamento;
}

/** Body of POST /api/lancamentos/{estornoId}/correcao: the value must equal the refund's. */
export interface CorrecaoRequest {
  valorCorrecao: number;
  dataPagamentoCorrecao: string;
  formaPagamentoCorrecao: FormaPagamento;
}

/** Only pending entries can be edited, paid or cancelled; the backend remains authoritative. */
export const ehPendente = (status: StatusLancamento): boolean => status === 'PENDENTE';
