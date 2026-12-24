import { ReceitaEstornavel } from './agendamento-cancelamento.model';

const emCentavos = (valor: number): number => Math.round(valor * 100);

/** Net amount received: every paid revenue of the appointment minus its refunds. */
export const recebidoLiquido = (receitas: ReceitaEstornavel[]): number =>
  receitas.reduce((total, r) => total + emCentavos(r.valorRestanteEstornavel), 0) / 100;

export const saldoRestante = (total: number, recebido: number): number =>
  Math.max(0, emCentavos(total) - emCentavos(recebido)) / 100;
