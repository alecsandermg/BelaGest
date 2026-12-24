/**
 * Date helpers pinned to the business time zone (America/Sao_Paulo).
 *
 * "Civil" dates are plain `YYYY-MM-DD` strings with no time zone, and times are `HH:mm`.
 * Nothing here depends on the browser's time zone: conversions between instants and civil
 * values always go through Intl with an explicit zone, and civil arithmetic uses UTC.
 */
export const FUSO_NEGOCIO = 'America/Sao_Paulo';
export const ABERTURA_MINUTOS = 8 * 60;
export const FECHAMENTO_MINUTOS = 22 * 60;

const PARTES = new Intl.DateTimeFormat('en-US', {
  timeZone: FUSO_NEGOCIO,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});
const OFFSET = new Intl.DateTimeFormat('en-US', {
  timeZone: FUSO_NEGOCIO,
  timeZoneName: 'longOffset',
});

const pad = (n: number) => String(n).padStart(2, '0');

function componentes(instante: Date | string): Record<string, string> {
  const partes: Record<string, string> = {};
  for (const parte of PARTES.formatToParts(new Date(instante))) {
    partes[parte.type] = parte.value;
  }
  return partes;
}

/** Offset of the business zone at an instant, in minutes (e.g. -180). */
function offsetEmMinutos(ms: number): number {
  const texto =
    OFFSET.formatToParts(new Date(ms)).find((p) => p.type === 'timeZoneName')?.value ?? '';
  const encontrado = /GMT([+-])(\d{2}):?(\d{2})?/.exec(texto);
  if (!encontrado) return 0;
  const minutos = Number(encontrado[2]) * 60 + Number(encontrado[3] ?? 0);
  return encontrado[1] === '-' ? -minutos : minutos;
}

const dataUtc = (civil: string): Date => {
  const [ano, mes, dia] = civil.split('-').map(Number);
  return new Date(Date.UTC(ano, mes - 1, dia));
};

export function ehDataCivil(valor: string | null | undefined): valor is string {
  return (
    !!valor &&
    /^\d{4}-\d{2}-\d{2}$/.test(valor) &&
    dataUtc(valor).toISOString().slice(0, 10) === valor
  );
}

/** Calendar date (YYYY-MM-DD) of an instant, as seen in São Paulo. */
export function dataCivilSP(instante: Date | string): string {
  const p = componentes(instante);
  return `${p['year']}-${p['month']}-${p['day']}`;
}

/** Time of day (HH:mm) of an instant, as seen in São Paulo. */
export function horaSP(instante: Date | string): string {
  const p = componentes(instante);
  return `${p['hour']}:${p['minute']}`;
}

export const hojeSP = (agora: Date = new Date()): string => dataCivilSP(agora);

export function somarDias(civil: string, dias: number): string {
  const data = dataUtc(civil);
  data.setUTCDate(data.getUTCDate() + dias);
  return data.toISOString().slice(0, 10);
}

/** Weeks run Monday to Sunday. */
export function inicioDaSemana(civil: string): string {
  const diaDaSemana = dataUtc(civil).getUTCDay();
  return somarDias(civil, -((diaDaSemana + 6) % 7));
}

export const diasDaSemana = (inicio: string): string[] =>
  Array.from({ length: 7 }, (_, i) => somarDias(inicio, i));

/** ISO-8601 with the São Paulo offset for a civil date and time, e.g. 2026-12-01T10:00:00-03:00. */
export function paraIsoSP(civil: string, hora: string): string {
  const [ano, mes, dia] = civil.split('-').map(Number);
  const [h, m] = hora.split(':').map(Number);
  const local = Date.UTC(ano, mes - 1, dia, h, m);
  // Two passes resolve the offset even around historical daylight-saving changes.
  const aproximado = offsetEmMinutos(local + 3 * 3600_000);
  const offset = offsetEmMinutos(local - aproximado * 60_000);
  const sinal = offset < 0 ? '-' : '+';
  const absoluto = Math.abs(offset);
  return `${civil}T${pad(h)}:${pad(m)}:00${sinal}${pad(Math.floor(absoluto / 60))}:${pad(absoluto % 60)}`;
}

export const minutosDoDia = (hora: string): number => {
  const [h, m] = hora.split(':').map(Number);
  return h * 60 + m;
};

/** True when the appointment starts before 08:00 or ends after 22:00 of its start day. */
export const foraDoHorarioComercial = (hora: string, duracaoMinutos: number): boolean => {
  const inicio = minutosDoDia(hora);
  return inicio < ABERTURA_MINUTOS || inicio + duracaoMinutos > FECHAMENTO_MINUTOS;
};

const formatadorDia = (opcoes: Intl.DateTimeFormatOptions) =>
  new Intl.DateTimeFormat('pt-BR', { ...opcoes, timeZone: 'UTC' });
const DIA_SEMANA_CURTO = formatadorDia({ weekday: 'short' });
const DIA_COMPLETO = formatadorDia({ weekday: 'long', day: 'numeric', month: 'long' });
const DIA_MES = formatadorDia({ day: 'numeric', month: 'short' });
const DIA_MES_ANO = formatadorDia({ day: 'numeric', month: 'short', year: 'numeric' });

export const rotuloDiaSemana = (civil: string): string =>
  DIA_SEMANA_CURTO.format(dataUtc(civil)).replace('.', '');
export const rotuloDiaCompleto = (civil: string): string => DIA_COMPLETO.format(dataUtc(civil));
export const numeroDoDia = (civil: string): string => String(Number(civil.slice(8, 10)));
export const rotuloSemana = (inicio: string): string =>
  `${DIA_MES.format(dataUtc(inicio))} a ${DIA_MES_ANO.format(dataUtc(somarDias(inicio, 6)))}`;

export function formatarDataCivil(civil: string): string {
  const [ano, mes, dia] = civil.split('-');
  return `${dia}/${mes}/${ano}`;
}

export const formatarDataHoraSP = (instante: Date | string): string =>
  `${formatarDataCivil(dataCivilSP(instante))} ${horaSP(instante)}`;
