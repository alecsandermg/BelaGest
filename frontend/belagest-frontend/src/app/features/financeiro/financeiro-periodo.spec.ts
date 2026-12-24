import { formatarMoeda, mesAtual, validarPeriodo } from './financeiro-periodo';

describe('financeiro-periodo', () => {
  describe('mesAtual', () => {
    it.each([
      ['2026-12-10', '2026-12-01', '2026-12-31'],
      ['2026-02-15', '2026-02-01', '2026-02-28'],
      ['2028-02-29', '2028-02-01', '2028-02-29'],
      ['2026-04-30', '2026-04-01', '2026-04-30'],
      ['2026-01-01', '2026-01-01', '2026-01-31'],
    ])('for %s spans %s to %s', (hoje, inicio, fim) => {
      expect(mesAtual(hoje)).toEqual({ inicio, fim });
    });
  });

  describe('validarPeriodo', () => {
    it('accepts a valid range, including a single day', () => {
      expect(validarPeriodo('2026-12-01', '2026-12-31')).toBeNull();
      expect(validarPeriodo('2026-12-10', '2026-12-10')).toBeNull();
    });

    it('rejects empty or malformed dates', () => {
      expect(validarPeriodo('', '2026-12-31')).toContain('Informe as datas');
      expect(validarPeriodo('2026-12-01', '')).toContain('Informe as datas');
      expect(validarPeriodo('2026-02-30', '2026-03-10')).toContain('Informe as datas');
    });

    it('rejects a start after the end', () => {
      expect(validarPeriodo('2026-12-31', '2026-12-01')).toContain('anterior ou igual');
    });

    it('accepts up to 366 days and rejects more', () => {
      expect(validarPeriodo('2026-01-01', '2027-01-01')).toBeNull(); // 366 days
      expect(validarPeriodo('2026-01-01', '2027-01-02')).toContain('no máximo 366 dias');
    });
  });

  it('formats money as Brazilian Real', () => {
    const normalizar = (s: string) => s.replace(/\s/g, ' ');
    expect(normalizar(formatarMoeda(1234.5))).toBe('R$ 1.234,50');
    expect(normalizar(formatarMoeda(0))).toBe('R$ 0,00');
    expect(normalizar(formatarMoeda(-80))).toBe('-R$ 80,00');
  });
});
