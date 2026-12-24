import { ehDataCivil, hojeSP, somarDias } from '../agendamentos/agendamento-datas';

/** Same limit the backend enforces on report periods. */
export const MAXIMO_DIAS_PERIODO = 366;

export interface Periodo {
  inicio: string;
  fim: string;
}

/** First and last day of the month containing `hoje` (civil date, São Paulo by default). */
export function mesAtual(hoje: string = hojeSP()): Periodo {
  const inicio = `${hoje.slice(0, 7)}-01`;
  // inicio + 31 days always lands in the next month
  const proximoMes = `${somarDias(inicio, 31).slice(0, 7)}-01`;
  return { inicio, fim: somarDias(proximoMes, -1) };
}

const diasEntre = (inicio: string, fim: string): number =>
  Math.round((Date.parse(`${fim}T00:00:00Z`) - Date.parse(`${inicio}T00:00:00Z`)) / 86_400_000) + 1;

/** Returns a user-facing message, or null when the period can be sent to the API. */
export function validarPeriodo(inicio: string, fim: string): string | null {
  if (!ehDataCivil(inicio) || !ehDataCivil(fim)) return 'Informe as datas de início e de fim.';
  if (inicio > fim) return 'A data de início deve ser anterior ou igual à data de fim.';
  if (diasEntre(inicio, fim) > MAXIMO_DIAS_PERIODO)
    return `O período deve ter no máximo ${MAXIMO_DIAS_PERIODO} dias.`;
  return null;
}

const BRL = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

export const formatarMoeda = (valor: number): string => BRL.format(valor);
