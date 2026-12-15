export type AgendamentoStatus = 'AGENDADO' | 'CONFIRMADO' | 'CONCLUIDO' | 'CANCELADO';

export const STATUS_ROTULOS: Record<AgendamentoStatus, string> = {
  AGENDADO: 'Agendado',
  CONFIRMADO: 'Confirmado',
  CONCLUIDO: 'Concluído',
  CANCELADO: 'Cancelado',
};

/** Mirrors AgendamentoServicoResponse: price and duration applied to this appointment. */
export interface AgendamentoServico {
  servicoId: number;
  nome: string;
  precoAplicado: number;
  duracaoAplicada: number;
}

/** Mirrors AgendamentoResponse. Dates are ISO-8601 with offset (America/Sao_Paulo). */
export interface Agendamento {
  id: number;
  clienteId: number;
  clienteNome: string;
  dataHoraInicio: string;
  dataHoraFim: string;
  status: AgendamentoStatus;
  observacoes: string | null;
  dataCancelamento: string | null;
  precoTotal: number;
  duracaoTotalMinutos: number;
  foraDoHorarioComercial: boolean;
  servicos: AgendamentoServico[];
  dataCriacao: string;
  dataAtualizacao: string;
}

/** Body of POST and PUT (PUT replaces all editable fields). */
export interface AgendamentoRequest {
  clienteId: number;
  dataHoraInicio: string;
  servicoIds: number[];
  observacoes: string | null;
}

export interface AgendamentoStatusRequest {
  status: AgendamentoStatus;
  /** Only accepted by the backend when cancelling. */
  motivo?: string;
}

// Mirrors the backend transition rules; the backend remains authoritative.
export const podeEditar = (status: AgendamentoStatus): boolean =>
  status === 'AGENDADO' || status === 'CONFIRMADO';
export const podeConfirmar = (status: AgendamentoStatus): boolean => status === 'AGENDADO';
export const podeConcluir = (status: AgendamentoStatus): boolean => status === 'CONFIRMADO';
export const podeCancelar = (status: AgendamentoStatus): boolean => podeEditar(status);

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
export const formatarPreco = (preco: number): string => moeda.format(preco);
