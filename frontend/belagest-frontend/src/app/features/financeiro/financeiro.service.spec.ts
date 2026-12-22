import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { FinanceiroService, mensagemDeErroFinanceiro } from './financeiro.service';
import { HttpErrorResponse } from '@angular/common/http';

const URL = `${environment.apiUrl}/api/lancamentos`;

describe('FinanceiroService', () => {
  let service: FinanceiroService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(FinanceiroService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('requests the summary with inicio and fim and returns the backend property names untouched', () => {
    const resumo = {
      inicio: '2026-12-01',
      fim: '2026-12-31',
      receitaBruta: 1000,
      despesasOperacionais: 300,
      estornos: 50,
      resultadoLiquido: 650,
      aReceberPendente: 200,
      aPagarPendente: 100,
      aReceberVencido: 80,
      aPagarVencido: 40,
    };
    let recebido: unknown;
    service.resumo('2026-12-01', '2026-12-31').subscribe((r) => (recebido = r));

    const req = http.expectOne((r) => r.url === `${URL}/resumo`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('inicio')).toBe('2026-12-01');
    expect(req.request.params.get('fim')).toBe('2026-12-31');
    expect(req.request.params.keys().sort()).toEqual(['fim', 'inicio']);
    req.flush(resumo);
    expect(recebido).toEqual(resumo);
  });

  it('requests the category report with inicio and fim', () => {
    const relatorio = {
      inicio: '2026-12-01',
      fim: '2026-12-31',
      categorias: [
        {
          categoriaId: 1,
          categoriaNome: 'Serviços',
          tipo: 'RECEITA',
          totalPago: 500,
          estornos: 50,
          resultado: 450,
        },
      ],
    };
    let recebido: unknown;
    service.categorias('2026-12-01', '2026-12-31').subscribe((r) => (recebido = r));

    const req = http.expectOne((r) => r.url === `${URL}/relatorio/categorias`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('inicio')).toBe('2026-12-01');
    expect(req.request.params.get('fim')).toBe('2026-12-31');
    req.flush(relatorio);
    expect(recebido).toEqual(relatorio);
  });

  it.each([
    ['aReceber', 'a-receber'],
    ['aPagar', 'a-pagar'],
  ] as const)('%s sends only the filters that were given', (metodo, caminho) => {
    service[metodo]().subscribe();
    const semFiltro = http.expectOne(`${URL}/${caminho}`);
    expect(semFiltro.request.params.keys()).toEqual([]);
    semFiltro.flush({ conteudo: [], pagina: 0, tamanho: 20, totalElementos: 0, totalPaginas: 0 });

    service[metodo]({ vencimento: 'VENCIDO', pagina: 1, tamanho: 100 }).subscribe();
    const req = http.expectOne((r) => r.url === `${URL}/${caminho}`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('vencimento')).toBe('VENCIDO');
    expect(req.request.params.get('pagina')).toBe('1');
    expect(req.request.params.get('tamanho')).toBe('100');
    req.flush({ conteudo: [], pagina: 1, tamanho: 100, totalElementos: 0, totalPaginas: 0 });
  });

  it('translates HTTP failures into Portuguese messages', () => {
    const falha = (status: number, error: unknown = null) =>
      new HttpErrorResponse({ status, error });

    expect(mensagemDeErroFinanceiro(falha(401))).toContain('sessão expirou');
    expect(mensagemDeErroFinanceiro(falha(400, { message: 'Período inválido.' }))).toBe(
      'Período inválido.',
    );
    expect(mensagemDeErroFinanceiro(falha(400))).toContain('inválido');
    expect(mensagemDeErroFinanceiro(falha(0))).toContain('conectar ao servidor');
    expect(mensagemDeErroFinanceiro(falha(500))).toContain('Não foi possível carregar');
  });
});
