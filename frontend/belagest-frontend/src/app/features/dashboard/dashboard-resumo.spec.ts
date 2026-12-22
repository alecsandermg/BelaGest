import { Agendamento, AgendamentoStatus } from '../agendamentos/agendamento.model';
import {
  contarDoDia,
  DIAS_DA_JANELA,
  janelaDeAgendamentos,
  MAX_PROXIMOS,
  proximosAgendamentos,
} from './dashboard-resumo';

const agendamento = (
  id: number,
  inicio: string,
  fim: string,
  status: AgendamentoStatus = 'AGENDADO',
): Agendamento => ({
  id,
  clienteId: 1,
  clienteNome: `Cliente ${id}`,
  dataHoraInicio: inicio,
  dataHoraFim: fim,
  status,
  observacoes: null,
  dataCancelamento: null,
  precoTotal: 100,
  duracaoTotalMinutos: 60,
  foraDoHorarioComercial: false,
  servicos: [],
  dataCriacao: '2026-12-01T09:00:00-03:00',
  dataAtualizacao: '2026-12-01T09:00:00-03:00',
});

// Thursday 10/12/2026, 12:00 in São Paulo.
const AGORA = new Date('2026-12-10T15:00:00Z');
const hora = (h: number, m = 0, dia = '10') =>
  `2026-12-${dia}T${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:00-03:00`;

describe('janelaDeAgendamentos', () => {
  it('spans today at 00:00 up to seven calendar days later at 00:00 in São Paulo', () => {
    expect(DIAS_DA_JANELA).toBe(7);
    expect(janelaDeAgendamentos(AGORA)).toEqual({
      hoje: '2026-12-10',
      inicio: '2026-12-10T00:00:00-03:00',
      fim: '2026-12-17T00:00:00-03:00',
    });
  });

  it('is still the same day one second before São Paulo midnight (02:59:59Z)', () => {
    const janela = janelaDeAgendamentos(new Date('2026-12-11T02:59:59Z'));

    expect(janela.hoje).toBe('2026-12-10');
    expect(janela.fim).toBe('2026-12-17T00:00:00-03:00');
  });

  it('rolls over exactly at São Paulo midnight (03:00:00Z), not at UTC midnight', () => {
    expect(janelaDeAgendamentos(new Date('2026-12-11T03:00:00Z')).hoje).toBe('2026-12-11');
    // 21:00 in São Paulo is already the next day in UTC.
    expect(janelaDeAgendamentos(new Date('2026-12-11T00:00:00Z')).hoje).toBe('2026-12-10');
  });

  it('crosses month and year boundaries', () => {
    expect(janelaDeAgendamentos(new Date('2026-12-28T15:00:00Z'))).toEqual({
      hoje: '2026-12-28',
      inicio: '2026-12-28T00:00:00-03:00',
      fim: '2027-01-04T00:00:00-03:00',
    });
  });

  it('counts calendar days, so a 28 February start ends on 7 March in a non-leap year', () => {
    expect(janelaDeAgendamentos(new Date('2027-02-28T15:00:00Z')).fim).toBe(
      '2027-03-07T00:00:00-03:00',
    );
  });
});

describe('contarDoDia', () => {
  it('counts AGENDADO, CONFIRMADO and CONCLUIDO and excludes CANCELADO', () => {
    const lista = [
      agendamento(1, hora(9), hora(10), 'AGENDADO'),
      agendamento(2, hora(10), hora(11), 'CONFIRMADO'),
      agendamento(3, hora(11), hora(12), 'CONCLUIDO'),
      agendamento(4, hora(12), hora(13), 'CANCELADO'),
    ];

    expect(contarDoDia(lista, '2026-12-10')).toBe(3);
  });

  it('counts only appointments that start today, even when the list covers the whole week', () => {
    const lista = [
      agendamento(1, hora(9), hora(10)),
      agendamento(2, hora(9, 0, '11'), hora(10, 0, '11')),
      agendamento(3, hora(9, 0, '16'), hora(10, 0, '16')),
      agendamento(4, hora(15), hora(16), 'CONFIRMADO'),
    ];

    expect(contarDoDia(lista, '2026-12-10')).toBe(2);
  });

  it('is zero for an empty list or when everything is cancelled', () => {
    expect(contarDoDia([], '2026-12-10')).toBe(0);
    expect(contarDoDia([agendamento(1, hora(9), hora(10), 'CANCELADO')], '2026-12-10')).toBe(0);
  });

  it('uses the São Paulo start date, whatever offset the instant is written in', () => {
    const lista = [
      agendamento(1, '2026-12-10T00:00:00-03:00', '2026-12-10T01:00:00-03:00'),
      agendamento(2, '2026-12-10T23:59:00-03:00', '2026-12-11T00:30:00-03:00'),
      // 22:30 in São Paulo on the 10th, already the 11th in UTC.
      agendamento(3, '2026-12-11T01:30:00Z', '2026-12-11T02:30:00Z'),
      agendamento(4, '2026-12-11T00:00:00-03:00', '2026-12-11T01:00:00-03:00'),
      agendamento(5, '2026-12-09T23:59:59-03:00', '2026-12-10T00:30:00-03:00'),
    ];

    expect(contarDoDia(lista, '2026-12-10')).toBe(3);
  });
});

describe('proximosAgendamentos', () => {
  it('keeps only AGENDADO and CONFIRMADO', () => {
    const lista = [
      agendamento(1, hora(13), hora(14), 'AGENDADO'),
      agendamento(2, hora(14), hora(15), 'CONFIRMADO'),
      agendamento(3, hora(15), hora(16), 'CONCLUIDO'),
      agendamento(4, hora(16), hora(17), 'CANCELADO'),
    ];

    expect(proximosAgendamentos(lista, AGORA).map((a) => a.id)).toEqual([1, 2]);
  });

  it('drops appointments that already ended, including one ending exactly now', () => {
    const lista = [
      agendamento(1, hora(9), hora(10)),
      agendamento(2, hora(11), hora(12)),
      agendamento(3, hora(11, 59), hora(12, 1)),
    ];

    expect(proximosAgendamentos(lista, AGORA).map((a) => a.id)).toEqual([3]);
  });

  it('includes appointments in progress and ones starting exactly now', () => {
    const lista = [
      agendamento(1, hora(11, 30), hora(12, 30)),
      agendamento(2, hora(12), hora(13)),
    ];

    expect(proximosAgendamentos(lista, AGORA).map((a) => a.id)).toEqual([1, 2]);
  });

  it('compares instants, not wall-clock strings, across offsets', () => {
    // Ends at 11:30 UTC = 08:30 in São Paulo: before "now".
    const lista = [agendamento(1, '2026-12-10T10:30:00Z', '2026-12-10T11:30:00Z')];

    expect(proximosAgendamentos(lista, AGORA)).toEqual([]);
  });

  it('preserves the order received instead of re-sorting', () => {
    const lista = [
      agendamento(3, hora(15), hora(16)),
      agendamento(1, hora(13), hora(14)),
      agendamento(2, hora(14), hora(15)),
    ];

    expect(proximosAgendamentos(lista, AGORA).map((a) => a.id)).toEqual([3, 1, 2]);
  });

  it('returns at most five, taking the first eligible ones', () => {
    const lista = [agendamento(0, hora(9), hora(10))];
    for (let i = 1; i <= 8; i++) {
      lista.push(agendamento(i, hora(12 + i), hora(13 + i)));
    }

    const proximos = proximosAgendamentos(lista, AGORA);

    expect(MAX_PROXIMOS).toBe(5);
    expect(proximos.map((a) => a.id)).toEqual([1, 2, 3, 4, 5]);
  });

  it('is empty for an empty list', () => {
    expect(proximosAgendamentos([], AGORA)).toEqual([]);
  });

  it('looks across the whole week and keeps chronological order across days', () => {
    const dia = (d: string, h: number) => agendamento(Number(d) * 100 + h, hora(h, 0, d), hora(h + 1, 0, d));
    const lista = [dia('10', 13), dia('11', 9), dia('13', 14), dia('15', 10), dia('16', 8), dia('16', 9)];

    expect(proximosAgendamentos(lista, AGORA).map((a) => a.id)).toEqual([
      1013, 1109, 1314, 1510, 1608,
    ]);
  });
});
