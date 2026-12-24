import { Agendamento } from './agendamento.model';

/** Payment methods accepted by the refund endpoints (FormaPagamentoEstorno). */
export type FormaEstorno = 'PIX' | 'DINHEIRO' | 'CARTAO_DEBITO' | 'CARTAO_CREDITO' | 'TRANSFERENCIA';

/** Mirrors ReceitaEstornavelResponse: a paid revenue of the appointment and what can still be refunded. */
export interface ReceitaEstornavel {
  receitaId: number;
  descricao: string;
  valorOriginal: number;
  dataPagamentoOriginal: string;
  formaPagamentoOriginal: FormaEstorno;
  valorJaEstornado: number;
  valorRestanteEstornavel: number;
}

/** Mirrors EstornoCancelamentoRequest. The same revenue may appear in several items. */
export interface EstornoCancelamentoRequest {
  receitaId: number;
  valorEstorno: number;
  dataPagamentoEstorno: string;
  formaPagamentoEstorno: FormaEstorno;
}

/** Body of POST /api/agendamentos/{id}/cancelamento (optional on the backend). */
export interface AgendamentoCancelamentoRequest {
  motivo?: string;
  estornos?: EstornoCancelamentoRequest[];
}

/** Mirrors EstornoRegistradoResponse. */
export interface EstornoRegistrado {
  estornoId: number;
  receitaId: number;
  valorEstorno: number;
  dataPagamentoEstorno: string;
  formaPagamentoEstorno: FormaEstorno;
}

/** Mirrors AgendamentoCancelamentoResponse. */
export interface AgendamentoCancelamentoResponse {
  agendamento: Agendamento;
  estornos: EstornoRegistrado[];
  receitasPendentesCanceladas: number[];
}
