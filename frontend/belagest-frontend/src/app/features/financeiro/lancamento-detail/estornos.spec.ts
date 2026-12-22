import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { Lancamento } from '../financeiro.model';
import { LancamentoService } from '../lancamento.service';
import { LancamentoDetail } from './lancamento-detail';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const LANC = `${API}/api/lancamentos`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

const lanc = (id: number, extra: Partial<Lancamento> = {}): Lancamento => ({
  id,
  tipo: 'RECEITA',
  status: 'PAGO',
  categoriaId: 1,
  categoriaNome: 'Serviços',
  agendamentoId: null,
  clienteId: null,
  clienteNome: null,
  descricao: `Receita ${id}`,
  valor: 200,
  dataVencimento: null,
  dataPagamento: '2026-12-01',
  formaPagamento: 'PIX',
  motivoCancelamento: null,
  dataCancelamento: null,
  observacoes: null,
  dataCriacao: '',
  dataAtualizacao: '',
  origemId: null,
  corrigeId: null,
  despesaRecorrenteId: null,
  competencia: null,
  ...extra,
});
const estorno = (id: number, origem: number, valor: number, extra: Partial<Lancamento> = {}) =>
  lanc(id, { tipo: 'ESTORNO', origemId: origem, valor, dataPagamento: '2026-12-05', formaPagamento: 'DINHEIRO', ...extra });
const pagina = (conteudo: Lancamento[], extra: Record<string, number> = {}) => ({
  conteudo,
  pagina: 0,
  tamanho: 100,
  totalElementos: conteudo.length,
  totalPaginas: 1,
  ...extra,
});

describe('LancamentoService (refunds)', () => {
  let service: LancamentoService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(LancamentoService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('posts refunds and corrections with the backend bodies and the Idempotency-Key', () => {
    service.estornar(5, { valorEstorno: 50, dataPagamentoEstorno: '2026-12-10', formaPagamentoEstorno: 'PIX' }, 'k1').subscribe();
    const e = http.expectOne(`${LANC}/5/estornos`);
    expect(e.request.method).toBe('POST');
    expect(e.request.body).toEqual({ valorEstorno: 50, dataPagamentoEstorno: '2026-12-10', formaPagamentoEstorno: 'PIX' });
    expect(e.request.headers.get('Idempotency-Key')).toBe('k1');
    e.flush({});

    service.corrigir(9, { valorCorrecao: 50, dataPagamentoCorrecao: '2026-12-10', formaPagamentoCorrecao: 'PIX' }, 'k2').subscribe();
    const c = http.expectOne(`${LANC}/9/correcao`);
    expect(c.request.method).toBe('POST');
    expect(c.request.body).toEqual({ valorCorrecao: 50, dataPagamentoCorrecao: '2026-12-10', formaPagamentoCorrecao: 'PIX' });
    expect(c.request.headers.get('Idempotency-Key')).toBe('k2');
    c.flush({});
  });

  it('reads refunds of one revenue across pages, keeping only that revenue', async () => {
    let resultado: unknown;
    service.estornosDe(5).subscribe((r) => (resultado = r));
    const p0 = http.expectOne((r) => r.url === LANC && r.params.get('pagina') === '0');
    expect(p0.request.params.get('tipo')).toBe('ESTORNO');
    expect(p0.request.params.get('status')).toBe('PAGO');
    expect(p0.request.params.get('tamanho')).toBe('100');
    p0.flush(pagina([estorno(10, 5, 20), estorno(11, 6, 99)], { totalPaginas: 2 }));
    const p1 = http.expectOne((r) => r.url === LANC && r.params.get('pagina') === '1');
    p1.flush(pagina([estorno(12, 5, 30)], { pagina: 1, totalPaginas: 2 }));
    expect(resultado).toEqual({ estornos: [estorno(10, 5, 20), estorno(12, 5, 30)], completo: true });
  });

  it('flags the result as incomplete beyond five pages', () => {
    let resultado: { completo: boolean } | undefined;
    service.estornosDe(5).subscribe((r) => (resultado = r));
    for (let i = 0; i < 5; i++) {
      http.expectOne((r) => r.url === LANC && r.params.get('pagina') === String(i)).flush(pagina([], { pagina: i, totalPaginas: 9 }));
    }
    expect(resultado!.completo).toBe(false);
  });
});

describe('LancamentoDetail (refunds and corrections)', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement as HTMLElement;
  const reqLista = (): TestRequest =>
    http.expectOne((r) => r.url === LANC && r.params.get('tipo') === 'ESTORNO' && r.params.get('pagina') === '0');
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.trim() === texto) as HTMLButtonElement;
  const clicar = (e: Element) => {
    (e as HTMLElement).click();
    harness.detectChanges();
  };
  const definir = (id: string, valor: string) => {
    const c = el().querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const saldo = () =>
    Object.fromEntries(
      Array.from(el().querySelectorAll('[data-saldo] > div')).map((d) => [
        normalizar(d.querySelector('dt')!.textContent),
        normalizar(d.querySelector('dd')!.textContent),
      ]),
    );

  const abrirReceita = async (estornos: Lancamento[] = [], receita = lanc(5)) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos/5', LancamentoDetail);
    http.expectOne(`${LANC}/5`).flush(receita);
    http.expectOne(`${LANC}/5/historico`).flush([]);
    reqLista().flush(pagina(estornos));
    harness.detectChanges();
  };
  const abrirEstorno = async (e = estorno(9, 5, 50)) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos/9', LancamentoDetail);
    http.expectOne(`${LANC}/9`).flush(e);
    http.expectOne(`${LANC}/9/historico`).flush([]);
    harness.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-10T15:00:00Z'));
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'financeiro/lancamentos/:id', component: LancamentoDetail }, { path: 'login', component: Stub }]),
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

  describe('refund of a paid revenue', () => {
    it('shows the original amount, previous refunds and the refundable balance', async () => {
      await abrirReceita([estorno(10, 5, 50), estorno(11, 5, 30.5)]);
      expect(saldo()).toEqual({
        'Valor original': 'R$ 200,00',
        'Já estornado': 'R$ 80,50',
        'Saldo estornável': 'R$ 119,50',
      });
      const itens = Array.from(el().querySelectorAll('.estornos li')).map((l) => normalizar(l.textContent));
      expect(itens[0]).toContain('Estorno Nº 10');
      expect(itens[0]).toContain('R$ 50,00');
      expect(el().querySelector('.estornos a[href="/financeiro/lancamentos/10"]')).not.toBeNull();
    });

    it.each([
      ['pending', { status: 'PENDENTE' as const }],
      ['cancelled', { status: 'CANCELADO' as const }],
      ['an expense', { tipo: 'DESPESA' as const }],
    ])('is not offered for %s entries', async (_nome, extra) => {
      harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/financeiro/lancamentos/5', LancamentoDetail);
      http.expectOne(`${LANC}/5`).flush(lanc(5, extra));
      http.expectOne(`${LANC}/5/historico`).flush([]);
      harness.detectChanges();
      expect(el().querySelector('[data-secao="estornos"]')).toBeNull();
      http.expectNone((r) => r.params.get('tipo') === 'ESTORNO');
    });

    it('hides the action when the revenue is fully refunded', async () => {
      await abrirReceita([estorno(10, 5, 200)]);
      expect(botao('Registrar estorno')).toBeUndefined();
      expect(el().textContent).toContain('totalmente estornada');
    });

    it('defaults to the full balance, warns that the refund is final and requires a method', async () => {
      await abrirReceita([estorno(10, 5, 50)]);
      clicar(botao('Registrar estorno'));
      expect((el().querySelector('#est-valor') as HTMLInputElement).value).toBe('150');
      expect((el().querySelector('#est-data') as HTMLInputElement).value).toBe('2026-12-10');
      expect((el().querySelector('#est-data') as HTMLInputElement).min).toBe('2026-12-01');
      expect(el().querySelector('app-estorno-painel')!.textContent).toContain('não pode ser editado nem excluído');
      clicar(botao('Confirmar estorno'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('forma de pagamento');
      http.expectNone((r) => r.method === 'POST');
    });

    it('rejects amounts above the balance, zero, extra decimals, future dates and dates before the payment', async () => {
      await abrirReceita([estorno(10, 5, 50)]);
      clicar(botao('Registrar estorno'));
      definir('est-forma', 'PIX');
      const erro = () => el().querySelector('.painel .form-error')!.textContent;

      definir('est-valor', '150.01');
      clicar(botao('Confirmar estorno'));
      expect(erro()).toContain('não pode exceder o saldo estornável de');
      definir('est-valor', '0');
      clicar(botao('Confirmar estorno'));
      expect(erro()).toContain('maior que zero');
      definir('est-valor', '10.123');
      clicar(botao('Confirmar estorno'));
      expect(erro()).toContain('2 casas decimais');
      definir('est-valor', '10');
      definir('est-data', '2026-12-11');
      clicar(botao('Confirmar estorno'));
      expect(erro()).toContain('futuro');
      definir('est-data', '2026-11-30');
      clicar(botao('Confirmar estorno'));
      expect(erro()).toContain('anterior à data do pagamento');
      http.expectNone((r) => r.method === 'POST');
    });

    it('registers a partial refund with a UUID key and opens the refund entry', async () => {
      await abrirReceita();
      clicar(botao('Registrar estorno'));
      definir('est-valor', '75.5');
      definir('est-data', '2026-12-09');
      definir('est-forma', 'CARTAO_DEBITO');
      clicar(botao('Confirmar estorno'));

      const req = http.expectOne(`${LANC}/5/estornos`);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ valorEstorno: 75.5, dataPagamentoEstorno: '2026-12-09', formaPagamentoEstorno: 'CARTAO_DEBITO' });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(estorno(9, 5, 75.5));
      await harness.fixture.whenStable();

      expect(router.url).toBe('/financeiro/lancamentos/9');
      http.expectOne(`${LANC}/9`).flush(estorno(9, 5, 75.5));
      http.expectOne(`${LANC}/9/historico`).flush([]);
      harness.detectChanges();
      expect(el().querySelector('.success')!.textContent).toContain('Estorno registrado com sucesso');
      expect(el().querySelector('a[href="/financeiro/lancamentos/5"]')).not.toBeNull(); // link back to the revenue
    });

    it('registers a full refund when the default value is kept', async () => {
      await abrirReceita();
      clicar(botao('Registrar estorno'));
      definir('est-forma', 'PIX');
      clicar(botao('Confirmar estorno'));
      const req = http.expectOne(`${LANC}/5/estornos`);
      expect(req.request.body.valorEstorno).toBe(200);
      req.error(new ProgressEvent('error'));
    });

    it('reuses the key for an identical retry and generates a new one when the request changes', async () => {
      await abrirReceita();
      clicar(botao('Registrar estorno'));
      definir('est-forma', 'PIX');
      clicar(botao('Confirmar estorno'));
      const primeira = http.expectOne(`${LANC}/5/estornos`);
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.error(new ProgressEvent('error'));
      harness.detectChanges();
      expect(el().querySelector('.painel .alert')!.textContent).toContain('conectar ao servidor');

      clicar(botao('Confirmar estorno'));
      const segunda = http.expectOne(`${LANC}/5/estornos`);
      expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
      segunda.flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();

      definir('est-valor', '100');
      clicar(botao('Confirmar estorno'));
      const terceira = http.expectOne(`${LANC}/5/estornos`);
      expect(terceira.request.headers.get('Idempotency-Key')).not.toBe(chave);
      terceira.error(new ProgressEvent('error'));
    });

    it('keeps the panel and the typed data on a backend conflict and sends one request per click', async () => {
      await abrirReceita();
      clicar(botao('Registrar estorno'));
      definir('est-valor', '120');
      definir('est-forma', 'PIX');
      clicar(botao('Confirmar estorno'));
      clicar(botao('Registrando estorno…'));
      http
        .expectOne(`${LANC}/5/estornos`)
        .flush({ message: 'O estorno excede o valor ainda estornável da receita (R$ 80.00).' }, { status: 409, statusText: 'Conflict' });
      harness.detectChanges();
      expect(el().querySelector('.painel .alert')!.textContent).toContain('excede o valor ainda estornável');
      expect((el().querySelector('#est-valor') as HTMLInputElement).value).toBe('120');
      expect((el().querySelector('#est-forma') as HTMLSelectElement).value).toBe('PIX');
    });

    it('shows an error with retry when the refunds cannot be read, and falls back to backend validation', async () => {
      harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/financeiro/lancamentos/5', LancamentoDetail);
      http.expectOne(`${LANC}/5`).flush(lanc(5));
      http.expectOne(`${LANC}/5/historico`).flush([]);
      reqLista().flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();
      expect(el().querySelector('[data-secao="estornos"] [role="alert"]')!.textContent).toContain('Não foi possível carregar');
      clicar(botao('Tentar novamente'));
      reqLista().flush(pagina([]));
      harness.detectChanges();
      expect(saldo()['Saldo estornável']).toBe('R$ 200,00');
    });
  });

  describe('correction of a refund', () => {
    it('is offered on refunds only, explaining that a compensating revenue is created and the refund is preserved', async () => {
      await abrirEstorno();
      const secao = el().querySelector('[data-secao="correcao"]')!;
      expect(normalizar(secao.textContent)).toContain('cria uma nova receita paga');
      expect(normalizar(secao.textContent)).toContain('preservando o estorno original');
      expect(Array.from(el().querySelectorAll('button')).some((b) => /exclu|editar/i.test(b.textContent ?? ''))).toBe(false);
      expect(el().querySelector('a[href="/financeiro/lancamentos/5"]')).not.toBeNull();
      expect(el().querySelector('a[href$="/editar"]')).toBeNull();
      expect(el().querySelector('[data-secao="estornos"]')).toBeNull();
    });

    it('is not offered on ordinary revenues', async () => {
      await abrirReceita();
      expect(el().querySelector('[data-secao="correcao"]')).toBeNull();
    });

    it('keeps the value equal to the refund, validates date and method, and posts the correction with a key', async () => {
      await abrirEstorno();
      clicar(botao('Corrigir estorno'));
      const valor = el().querySelector('#est-valor') as HTMLInputElement;
      expect(valor.value).toBe('50');
      expect(valor.readOnly).toBe(true);
      clicar(botao('Confirmar correção'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('forma de pagamento');
      definir('est-data', '2026-12-11');
      definir('est-forma', 'PIX');
      clicar(botao('Confirmar correção'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('futuro');
      http.expectNone((r) => r.method === 'POST');

      definir('est-data', '2026-12-10');
      clicar(botao('Confirmar correção'));
      const req = http.expectOne(`${LANC}/9/correcao`);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ valorCorrecao: 50, dataPagamentoCorrecao: '2026-12-10', formaPagamentoCorrecao: 'PIX' });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(lanc(20, { corrigeId: 9, valor: 50 }));
      await harness.fixture.whenStable();

      expect(router.url).toBe('/financeiro/lancamentos/20');
      http.expectOne(`${LANC}/20`).flush(lanc(20, { corrigeId: 9, valor: 50 }));
      http.expectOne(`${LANC}/20/historico`).flush([]);
      reqLista().flush(pagina([]));
      harness.detectChanges();
      expect(el().querySelector('.success')!.textContent).toContain('receita compensatória');
      expect(el().querySelector('a[href="/financeiro/lancamentos/9"]')).not.toBeNull();
    });

    it('prevents duplicate submissions, reuses the key on retry and shows the already-corrected conflict', async () => {
      await abrirEstorno();
      clicar(botao('Corrigir estorno'));
      definir('est-forma', 'PIX');
      clicar(botao('Confirmar correção'));
      clicar(botao('Registrando correção…'));
      const primeira = http.expectOne(`${LANC}/9/correcao`);
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.error(new ProgressEvent('error'));
      harness.detectChanges();

      clicar(botao('Confirmar correção'));
      const segunda = http.expectOne(`${LANC}/9/correcao`);
      expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
      segunda.flush({ message: 'O estorno já foi corrigido.' }, { status: 409, statusText: 'Conflict' });
      harness.detectChanges();
      expect(el().querySelector('.painel .alert')!.textContent).toContain('O estorno já foi corrigido.');
    });
  });
});
