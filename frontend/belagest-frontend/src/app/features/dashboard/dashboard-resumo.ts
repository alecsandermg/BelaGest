import { dataCivilSP, hojeSP, paraIsoSP, somarDias } from '../agendamentos/agendamento-datas';
import { Agendamento, AgendamentoStatus } from '../agendamentos/agendamento.model';

export const MAX_PROXIMOS = 5;
/** Calendar days covered by the request, counting today. */
export const DIAS_DA_JANELA = 7;

// A cancelled appointment is not "scheduled"; everything else still counts for the day.
const STATUS_CONTADOS: readonly AgendamentoStatus[] = ['AGENDADO', 'CONFIRMADO', 'CONCLUIDO'];
const STATUS_PROXIMOS: readonly AgendamentoStatus[] = ['AGENDADO', 'CONFIRMADO'];

export interface JanelaDeAgendamentos {
  /** Calendar date (YYYY-MM-DD) of today in São Paulo. */
  hoje: string;
  /** Start of today, inclusive (ISO-8601 with offset). */
  inicio: string;
  /** Start of the day seven calendar days after today, exclusive (ISO-8601 with offset). */
  fim: string;
}

/** Today 00:00 up to, and excluding, today + 7 days at 00:00, all in São Paulo. */
export function janelaDeAgendamentos(agora: Date): JanelaDeAgendamentos {
  const hoje = hojeSP(agora);
  return {
    hoje,
    inicio: paraIsoSP(hoje, '00:00'),
    fim: paraIsoSP(somarDias(hoje, DIAS_DA_JANELA), '00:00'),
  };
}

/** Counts by start date in São Paulo, ignoring cancelled appointments. */
export const contarDoDia = (agendamentos: Agendamento[], dia: string): number =>
  agendamentos.filter(
    (a) => STATUS_CONTADOS.includes(a.status) && dataCivilSP(a.dataHoraInicio) === dia,
  ).length;

/**
 * Open appointments that have not ended yet, so one already in progress is included.
 * Keeps the order received from the API (chronological by start time).
 */
export function proximosAgendamentos(
  agendamentos: Agendamento[],
  agora: Date,
  limite = MAX_PROXIMOS,
): Agendamento[] {
  const instante = agora.getTime();
  return agendamentos
    .filter((a) => STATUS_PROXIMOS.includes(a.status) && Date.parse(a.dataHoraFim) > instante)
    .slice(0, limite);
}
