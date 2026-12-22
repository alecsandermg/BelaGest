import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { SessionService } from '../../../core/services/session.service';
import { Lancamento, Vencimento } from '../financeiro.model';
import { VisaoGeral } from './visao-geral';

@Component({ template: '' })
class Stub {}

const API = `${environment.apiUrl}/api/lancamentos`;

// Thursday 10/12/2026, 12:00 in São Paulo.
const AGORA = new Date('2026-12-10T15:00:00Z');

const resumo = {
  inicio: '2026-12-01',
  fim: '2026-12-31',
  receitaBruta: 1500.5,
  despesasOperacionais: 400,
  estornos: 100,
  resultadoLiquido: 1000.5,
  aReceberPendente: 250,
  aPagarPendente: 90,
  aReceberVencido: 50,
  aPagarVencido: 30,
};

const relatorio = {
  inicio: '2026-12-01',
  fim: '2026-12-31',
  categorias: [
    { categoriaId: 1, categoriaNome: 'Serviços', tipo: 'RECEITA', totalPago: 1500.5, estornos: 100, resultado: 1400.5 },
    { categoriaId: 2, categoriaNome: 'Produtos', tipo: 'RECEITA', totalPago: 300, estornos: 0, resultado: 300 },
    { categoriaId: 3, categoriaNome: 'Aluguel', tipo: 'DESPESA', totalPago: 400, estornos: 0, resultado: 400 },
  ],
};

const lancamento = (id: number, valor: number): Lancamento =>
  ({ id, tipo: 'RECEITA', status: 'PENDENTE', valor, descricao: `L${id}` }) as Lancamento;

const pagina = (conteudo: Lancamento[], totalElementos = conteudo.length) => ({
  conteudo,
  pagina: 0,
  tamanho: 100,
  totalElementos,
  totalPaginas: 1,
});

const erro = (status: number) => ({ status, statusText: 'Error' });
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

describe('VisaoGeral', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const open = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro', VisaoGeral);
  };
  const reqResumo = (inicio = '2026-12-01', fim = '2026-12-31') =>
    http.expectOne(
      (r) => r.url === `${API}/resumo` && r.params.get('inicio') === inicio && r.params.get('fim') === fim,
    );
  const reqCategorias = (inicio = '2026-12-01', fim = '2026-12-31') =>
    http.expectOne(
      (r) =>
        r.url === `${API}/relatorio/categorias` &&
        r.params.get('inicio') === inicio &&
        r.params.get('fim') === fim,
    );
  const reqPendentes = (caminho: 'a-receber' | 'a-pagar', vencimento: Vencimento): TestRequest =>
    http.expectOne(
      (r) =>
        r.url === `${API}/${caminho}` &&
        r.params.get('vencimento') === vencimento &&
        r.params.get('tamanho') === '100' &&
        r.params.get('pagina') === '0',
    );
  const responderPendencias = (
    receber: Record<Vencimento, ReturnType<typeof pagina>>,
    pagar: Record<Vencimento, ReturnType<typeof pagina>>,
  ) => {
    for (const v of ['VENCIDO', 'HOJE', 'FUTURO'] as const) {
      reqPendentes('a-receber', v).flush(receber[v]);
      reqPendentes('a-pagar', v).flush(pagar[v]);
    }
  };
  const vazio = { VENCIDO: pagina([]), HOJE: pagina([]), FUTURO: pagina([]) };
  const responderTudo = () => {
    reqResumo().flush(resumo);
    reqCategorias().flush(relatorio);
    responderPendencias(
      {
        VENCIDO: pagina([lancamento(1, 10.1), lancamento(2, 20.2)]),
        HOJE: pagina([lancamento(3, 99)]),
        FUTURO: pagina([]),
      },
      vazio,
    );
    harness.detectChanges();
  };
  const cartao = (id: string) => el().querySelector<HTMLElement>(`[data-cartao="${id}"]`)!;
  const valorDoCartao = (id: string) => normalizar(cartao(id).querySelector('.cartao__valor')!.textContent);
  const input = (id: string) => el().querySelector<HTMLInputElement>(`#${id}`)!;
  const digitar = (id: string, valor: string) => {
    const campo = input(id);
    campo.value = valor;
    campo.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.trim() === texto)!;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'financeiro', component: VisaoGeral },
          { path: 'financeiro/a-receber', component: Stub },
          { path: 'financeiro/a-pagar', component: Stub },
          { path: 'login', component: Stub },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  it('defaults to the current month and requests each endpoint exactly once', async () => {
    await open();

    expect(input('periodo-inicio').value).toBe('2026-12-01');
    expect(input('periodo-fim').value).toBe('2026-12-31');
    responderTudo(); // expectOne fails on duplicates; verify() on anything left over
  });

  it('shows loading feedback before the responses arrive', async () => {
    await open();
    harness.detectChanges();

    expect(cartao('receita-bruta').textContent).toContain('Carregando');
    expect(el().querySelector('[role="status"]')!.textContent).toContain('Carregando');
    responderTudo();
    expect(el().querySelector('[role="status"]')).toBeNull();
  });

  it('shows the six summary cards formatted in BRL, with refunds kept separate from gross revenue', async () => {
    await open();
    responderTudo();

    const rotulos = Array.from(el().querySelectorAll('.cartao__rotulo')).map((d) => normalizar(d.textContent));
    expect(rotulos).toEqual([
      'Faturamento bruto',
      'Despesas operacionais',
      'Estornos',
      'Resultado líquido',
      'Contas a receber',
      'Contas a pagar',
    ]);
    expect(valorDoCartao('receita-bruta')).toBe('R$ 1.500,50'); // not reduced by the 100 of refunds
    expect(valorDoCartao('despesas')).toBe('R$ 400,00');
    expect(valorDoCartao('estornos')).toBe('R$ 100,00');
    expect(valorDoCartao('resultado')).toBe('R$ 1.000,50'); // as returned by the backend
    expect(valorDoCartao('a-receber')).toBe('R$ 250,00');
    expect(valorDoCartao('a-pagar')).toBe('R$ 90,00');
    expect(cartao('a-receber').textContent).toContain('independente do período');
    expect(cartao('resultado').textContent).toContain('Resultado positivo ou zerado');
  });

  it('flags a negative net result in text, not only in color', async () => {
    await open();
    reqResumo().flush({ ...resumo, resultadoLiquido: -75.25 });
    reqCategorias().flush(relatorio);
    responderPendencias(vazio, vazio);
    harness.detectChanges();

    expect(valorDoCartao('resultado')).toBe('-R$ 75,25');
    expect(cartao('resultado').textContent).toContain('Resultado negativo');
  });

  it('breaks categories into revenue, operational expenses and refunds, keeping the original category', async () => {
    await open();
    responderTudo();

    const grupos = Array.from(el().querySelectorAll('.grupo__titulo')).map((h) => normalizar(h.textContent));
    expect(grupos.slice(0, 3)).toEqual([
      'Receitas',
      'Despesas operacionais',
      'Estornos (categoria da receita original)',
    ]);
    const linhas = (grupo: string) =>
      Array.from(el().querySelectorAll(`.barra[data-grupo="${grupo}"]`)).map((l) => [
        normalizar(l.querySelector('.barra__nome')!.textContent),
        normalizar(l.querySelector('.barra__valor')!.textContent),
        normalizar(l.querySelector('.barra__detalhe')?.textContent) || null,
      ]);
    expect(linhas('receitas')).toEqual([
      ['Serviços', 'R$ 1.500,50', 'Resultado após estornos: R$ 1.400,50'],
      ['Produtos', 'R$ 300,00', null],
    ]);
    expect(linhas('despesas')).toEqual([['Aluguel', 'R$ 400,00', null]]);
    expect(linhas('estornos')).toEqual([['Serviços', 'R$ 100,00', null]]);
  });

  it('sizes bars relative to the largest value of the group', async () => {
    await open();
    responderTudo();

    const larguras = Array.from(
      el().querySelectorAll<HTMLElement>('.barra[data-grupo="receitas"] .barra__preenchimento'),
    ).map((b) => parseFloat(b.style.width));
    expect(larguras[0]).toBe(100);
    expect(larguras[1]).toBeCloseTo(20, 0);
  });

  it('summarizes receivables and payables by due bucket with links to their pages', async () => {
    await open();
    reqResumo().flush(resumo);
    reqCategorias().flush(relatorio);
    responderPendencias(
      {
        VENCIDO: pagina([lancamento(1, 10.1), lancamento(2, 20.2)]),
        HOJE: pagina([lancamento(3, 99)]),
        FUTURO: pagina([]),
      },
      {
        VENCIDO: pagina([]),
        HOJE: pagina([]),
        FUTURO: pagina([lancamento(4, 500)], 150), // more than one page: no partial sum
      },
    );
    harness.detectChanges();

    const grupo = (id: string) =>
      Array.from(el().querySelectorAll(`[data-pendencias="${id}"] .pendencias__linha`)).map((l) =>
        normalizar(l.textContent),
      );
    expect(grupo('receber')).toEqual([
      'Vencidas 2 lançamentos · R$ 50,00', // overdue total comes from the backend summary (aReceberVencido)
      'Vencem hoje 1 lançamento · R$ 99,00',
      'Futuras Nenhum lançamento',
    ]);
    expect(grupo('pagar')).toEqual([
      'Vencidas Nenhum lançamento',
      'Vencem hoje Nenhum lançamento',
      'Futuras 150 lançamentos',
    ]);
    const links = Array.from(el().querySelectorAll<HTMLAnchorElement>('.pendencias__link'));
    expect(links.map((a) => [a.textContent!.trim(), a.getAttribute('href')])).toEqual([
      ['Ver contas a receber', '/financeiro/a-receber'],
      ['Ver contas a pagar', '/financeiro/a-pagar'],
    ]);
  });

  it('shows the empty state when the period has no paid movement', async () => {
    await open();
    reqResumo().flush({ ...resumo, receitaBruta: 0, despesasOperacionais: 0, estornos: 0, resultadoLiquido: 0 });
    reqCategorias().flush({ ...relatorio, categorias: [] });
    responderPendencias(vazio, vazio);
    harness.detectChanges();

    expect(el().textContent).toContain('Nenhuma movimentação paga no período');
    expect(valorDoCartao('receita-bruta')).toBe('R$ 0,00');
  });

  it('reloads both reports when a custom range is chosen, without touching receivables and payables', async () => {
    await open();
    responderTudo();

    digitar('periodo-inicio', '2026-11-15');
    reqResumo('2026-11-15', '2026-12-31').flush({ ...resumo, receitaBruta: 10 });
    reqCategorias('2026-11-15', '2026-12-31').flush({ ...relatorio, categorias: [] });
    harness.detectChanges();

    expect(valorDoCartao('receita-bruta')).toBe('R$ 10,00');
    expect(el().querySelector('.resumo__periodo')!.textContent).toContain('15/11/2026 a 31/12/2026');
    http.expectNone((r) => r.url.includes('/a-receber') || r.url.includes('/a-pagar'));

    digitar('periodo-fim', '2026-12-20');
    reqResumo('2026-11-15', '2026-12-20').flush(resumo);
    reqCategorias('2026-11-15', '2026-12-20').flush(relatorio);
  });

  it('does not repeat a request when the same period is selected again', async () => {
    await open();
    responderTudo();

    digitar('periodo-inicio', '2026-12-01');
    http.expectNone((r) => r.url.startsWith(API));
  });

  it('validates the range before sending anything', async () => {
    await open();
    responderTudo();

    digitar('periodo-inicio', '2027-01-05'); // after the end
    http.expectNone((r) => r.url.startsWith(API));
    expect(el().querySelector('#periodo-erro')!.textContent).toContain('anterior ou igual');
    expect(input('periodo-inicio').getAttribute('aria-invalid')).toBe('true');
    expect(input('periodo-fim').getAttribute('aria-describedby')).toBe('periodo-erro');

    digitar('periodo-inicio', '');
    http.expectNone((r) => r.url.startsWith(API));
    expect(el().querySelector('#periodo-erro')!.textContent).toContain('Informe as datas');

    digitar('periodo-inicio', '2025-01-01'); // 2025-01-01..2026-12-31 is more than 366 days
    http.expectNone((r) => r.url.startsWith(API));
    expect(el().querySelector('#periodo-erro')!.textContent).toContain('366');

    digitar('periodo-inicio', '2026-12-05');
    reqResumo('2026-12-05', '2026-12-31').flush(resumo);
    reqCategorias('2026-12-05', '2026-12-31').flush(relatorio);
    harness.detectChanges();
    expect(el().querySelector('#periodo-erro')).toBeNull();
  });

  it('returns to the current month from the button', async () => {
    await open();
    responderTudo();
    digitar('periodo-inicio', '2026-12-05');
    reqResumo('2026-12-05', '2026-12-31').flush(resumo);
    reqCategorias('2026-12-05', '2026-12-31').flush(relatorio);

    botao('Mês atual').click();
    harness.detectChanges();

    expect(input('periodo-inicio').value).toBe('2026-12-01');
    reqResumo().flush(resumo);
    reqCategorias().flush(relatorio);
  });

  it('labels the date inputs and keeps native keyboard-focusable controls', async () => {
    await open();
    responderTudo();

    expect(el().querySelector('label[for="periodo-inicio"]')!.textContent).toContain('Data de início');
    expect(el().querySelector('label[for="periodo-fim"]')!.textContent).toContain('Data de fim');
    expect(el().querySelector('form')).not.toBeNull();
    expect(el().querySelectorAll('section[aria-labelledby]').length).toBeGreaterThanOrEqual(4);
  });

  it('shows per-section errors with retry and recovers', async () => {
    await open();
    reqResumo().flush(null, erro(500));
    reqCategorias().flush(null, erro(0));
    // The first failure cancels the remaining payables requests (forkJoin)
    for (const r of http.match((x) => x.url.includes('/a-receber'))) r.flush(pagina([]));
    for (const r of http.match((x) => x.url.includes('/a-pagar'))) if (!r.cancelled) r.flush(null, erro(500));
    harness.detectChanges();

    const alertas = Array.from(el().querySelectorAll('[role="alert"]')).map((a) => normalizar(a.textContent));
    expect(alertas).toHaveLength(3);
    expect(alertas[0]).toContain('Não foi possível carregar os dados financeiros');
    expect(alertas[1]).toContain('Não foi possível conectar ao servidor');
    expect(el().querySelector('.cartoes')).toBeNull();

    botao('Tentar novamente').click(); // summary
    reqResumo().flush(resumo);
    harness.detectChanges();

    expect(valorDoCartao('receita-bruta')).toBe('R$ 1.500,50');
    expect(el().querySelectorAll('[role="alert"]')).toHaveLength(2);

    botao('Tentar novamente').click(); // categories
    reqCategorias().flush(relatorio);
    harness.detectChanges();
    botao('Tentar novamente').click(); // receivables and payables
    responderPendencias(vazio, vazio);
    harness.detectChanges();
    expect(el().querySelectorAll('[role="alert"]')).toHaveLength(0);
  });

  it('sends the user to /login with a returnUrl when the session has expired', async () => {
    await open();
    reqResumo().flush(null, erro(401));
    reqCategorias().flush(null, erro(401));
    for (const r of http.match((x) => x.url.includes('/a-receber') || x.url.includes('/a-pagar'))) {
      if (!r.cancelled) r.flush(null, erro(401));
    }
    await harness.fixture.whenStable();

    expect(router.url).toContain('/login');
    expect(router.url).toContain('returnUrl');
  });
});
