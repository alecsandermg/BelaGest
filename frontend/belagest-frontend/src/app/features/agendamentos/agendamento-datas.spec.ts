import {
  dataCivilSP,
  diasDaSemana,
  ehDataCivil,
  foraDoHorarioComercial,
  formatarDataHoraSP,
  hojeSP,
  horaSP,
  inicioDaSemana,
  paraIsoSP,
  somarDias,
} from './agendamento-datas';

describe('agendamento-datas', () => {
  it('reads instants in America/Sao_Paulo without shifting the day', () => {
    expect(dataCivilSP('2026-12-01T13:00:00Z')).toBe('2026-12-01');
    expect(horaSP('2026-12-01T13:00:00Z')).toBe('10:00');
    // 02:30 UTC is still the previous evening in São Paulo
    expect(dataCivilSP('2026-12-02T02:30:00Z')).toBe('2026-12-01');
    expect(horaSP('2026-12-02T02:30:00Z')).toBe('23:30');
    // an offset string and the same instant in UTC give the same local reading
    expect(horaSP('2026-12-01T10:00:00-03:00')).toBe(horaSP('2026-12-01T13:00:00Z'));
    expect(formatarDataHoraSP('2026-12-02T02:30:00Z')).toBe('01/12/2026 23:30');
  });

  it('computes today in São Paulo rather than UTC', () => {
    expect(hojeSP(new Date('2026-12-10T02:00:00Z'))).toBe('2026-12-09');
    expect(hojeSP(new Date('2026-12-10T15:00:00Z'))).toBe('2026-12-10');
  });

  it('builds ISO-8601 values with the São Paulo offset', () => {
    expect(paraIsoSP('2026-12-01', '10:00')).toBe('2026-12-01T10:00:00-03:00');
    expect(paraIsoSP('2026-07-15', '23:59')).toBe('2026-07-15T23:59:00-03:00');
    // Brazil observed daylight saving time until 2019 (UTC-02:00 in summer)
    expect(paraIsoSP('2018-12-01', '10:00')).toBe('2018-12-01T10:00:00-02:00');
  });

  it('round-trips civil values through ISO strings', () => {
    const iso = paraIsoSP('2026-03-31', '00:00');
    expect(dataCivilSP(iso)).toBe('2026-03-31');
    expect(horaSP(iso)).toBe('00:00');
  });

  it('does civil date arithmetic and weeks from Monday to Sunday', () => {
    expect(somarDias('2026-12-30', 5)).toBe('2027-01-04');
    expect(somarDias('2026-03-01', -1)).toBe('2026-02-28');
    expect(inicioDaSemana('2026-12-10')).toBe('2026-12-07'); // Thursday
    expect(inicioDaSemana('2026-12-07')).toBe('2026-12-07'); // Monday
    expect(inicioDaSemana('2026-12-13')).toBe('2026-12-07'); // Sunday
    expect(diasDaSemana('2026-12-07')).toEqual([
      '2026-12-07',
      '2026-12-08',
      '2026-12-09',
      '2026-12-10',
      '2026-12-11',
      '2026-12-12',
      '2026-12-13',
    ]);
  });

  it('validates civil dates', () => {
    expect(ehDataCivil('2026-12-10')).toBe(true);
    expect(ehDataCivil('2026-02-30')).toBe(false);
    expect(ehDataCivil('10/12/2026')).toBe(false);
    expect(ehDataCivil(null)).toBe(false);
  });

  it('flags appointments outside 08:00-22:00 of their start day', () => {
    expect(foraDoHorarioComercial('10:00', 60)).toBe(false);
    expect(foraDoHorarioComercial('08:00', 60)).toBe(false);
    expect(foraDoHorarioComercial('21:00', 60)).toBe(false); // ends exactly at 22:00
    expect(foraDoHorarioComercial('07:59', 30)).toBe(true);
    expect(foraDoHorarioComercial('21:30', 60)).toBe(true);
    expect(foraDoHorarioComercial('22:00', 30)).toBe(true);
  });
});
