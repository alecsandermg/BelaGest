import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import {
  ChaveIdempotente,
  gerarUuid,
  LancamentoService,
  mensagemDeErroLancamento,
} from './lancamento.service';

const API = environment.apiUrl;
const URL = `${API}/api/lancamentos`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

describe('LancamentoService', () => {
  let service: LancamentoService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(LancamentoService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists with no parameters when no filter is given', () => {
    service.listar().subscribe();
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.keys()).toEqual([]);
    req.flush({ conteudo: [], pagina: 0, tamanho: 20, totalElementos: 0, totalPaginas: 0 });
  });

  it('sends every supported filter with the backend parameter names, skipping empty ones', () => {
    service
      .listar({
        tipo: 'RECEITA',
        status: 'PENDENTE',
        categoriaId: 3,
        clienteId: 4,
        agendamentoId: 5,
        vencimentoInicio: '2026-12-01',
        vencimentoFim: '2026-12-31',
        pagamentoInicio: '2026-11-01',
        pagamentoFim: '2026-11-30',
        pagina: 2,
        tamanho: 20,
        ordenarPor: 'valor',
        direcao: 'desc',
      })
      .subscribe();
    const req = http.expectOne((r) => r.url === URL);
    const p = req.request.params;
    expect(p.keys().sort()).toEqual(
      [
        'agendamentoId',
        'categoriaId',
        'clienteId',
        'direcao',
        'ordenarPor',
        'pagamentoFim',
        'pagamentoInicio',
        'pagina',
        'status',
        'tamanho',
        'tipo',
        'vencimentoFim',
        'vencimentoInicio',
      ].sort(),
    );
    expect(p.get('pagina')).toBe('2'); // zero-based, sent as given
    expect(p.get('categoriaId')).toBe('3');
    expect(p.get('direcao')).toBe('desc');
    req.flush({ conteudo: [], pagina: 2, tamanho: 20, totalElementos: 0, totalPaginas: 0 });

    service.listar({ tipo: undefined, pagina: 0 }).subscribe();
    const vazio = http.expectOne((r) => r.url === URL);
    expect(vazio.request.params.keys()).toEqual(['pagina']);
    expect(vazio.request.params.get('pagina')).toBe('0');
    vazio.flush({});
  });

  it('fetches one entry and its history', () => {
    service.buscar(7).subscribe();
    expect(http.expectOne(`${URL}/7`).request.method).toBe('GET');
    http.match(() => true).forEach((r) => r.flush({}));
    service.historico(7).subscribe();
    const req = http.expectOne(`${URL}/7/historico`);
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('creates with POST and only sends Idempotency-Key when given', () => {
    const dados = {
      tipo: 'DESPESA' as const,
      status: 'PENDENTE' as const,
      categoriaId: 1,
      descricao: 'Aluguel',
      valor: 100,
      dataVencimento: '2026-12-20',
    };
    service.criar(dados).subscribe();
    const semChave = http.expectOne(URL);
    expect(semChave.request.method).toBe('POST');
    expect(semChave.request.body).toEqual(dados);
    expect(semChave.request.headers.has('Idempotency-Key')).toBe(false);
    semChave.flush({});

    service.criar(dados, 'chave-1').subscribe();
    const comChave = http.expectOne(URL);
    expect(comChave.request.headers.get('Idempotency-Key')).toBe('chave-1');
    comChave.flush({});
  });

  it('updates with PUT', () => {
    const dados = {
      descricao: 'x',
      valor: 1,
      dataVencimento: '2026-12-20',
      categoriaId: 1,
      observacoes: null,
      clienteId: null,
    };
    service.atualizar(9, dados).subscribe();
    const req = http.expectOne(`${URL}/9`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(dados);
    req.flush({});
  });

  it('pays with PATCH, the payment body and the Idempotency-Key header', () => {
    service.pagar(9, { dataPagamento: '2026-12-10', formaPagamento: 'PIX' }, 'k').subscribe();
    const req = http.expectOne(`${URL}/9/pagamento`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ dataPagamento: '2026-12-10', formaPagamento: 'PIX' });
    expect(req.request.headers.get('Idempotency-Key')).toBe('k');
    req.flush({});
  });

  it('cancels with PATCH, sending the reason only when there is one', () => {
    service.cancelar(9, 'cliente desistiu').subscribe();
    const comMotivo = http.expectOne(`${URL}/9/cancelamento`);
    expect(comMotivo.request.method).toBe('PATCH');
    expect(comMotivo.request.body).toEqual({ motivo: 'cliente desistiu' });
    comMotivo.flush({});

    service.cancelar(9).subscribe();
    expect(http.expectOne(`${URL}/9/cancelamento`).request.body).toBeNull();
    http.match(() => true).forEach((r) => r.flush({}));
  });

  it('loads categories, optionally by type and including inactive ones', () => {
    service.categorias().subscribe();
    const todas = http.expectOne(`${API}/api/categorias-financeiras`);
    expect(todas.request.params.keys()).toEqual([]);
    todas.flush([]);

    service.categorias('DESPESA', true).subscribe();
    const req = http.expectOne((r) => r.url === `${API}/api/categorias-financeiras`);
    expect(req.request.params.get('tipo')).toBe('DESPESA');
    expect(req.request.params.get('incluirInativas')).toBe('true');
    req.flush([]);
  });
});

describe('mensagemDeErroLancamento', () => {
  const falha = (status: number, error: unknown = null) => new HttpErrorResponse({ status, error });

  it('translates statuses without exposing raw exceptions', () => {
    expect(mensagemDeErroLancamento(falha(401))).toContain('sessão expirou');
    expect(mensagemDeErroLancamento(falha(404))).toBe('Lançamento não encontrado.');
    expect(mensagemDeErroLancamento(falha(0))).toContain('conectar ao servidor');
    expect(mensagemDeErroLancamento(falha(500, { message: 'NullPointerException at x' }), 'salvar')).toBe(
      'Não foi possível salvar o lançamento. Tente novamente em instantes.',
    );
    expect(mensagemDeErroLancamento(falha(500), 'pagar')).toContain('registrar o pagamento');
    expect(mensagemDeErroLancamento(falha(500), 'cancelar')).toContain('cancelar o lançamento');
  });

  it('shows the backend message for 400 and 409 and has fallbacks', () => {
    expect(mensagemDeErroLancamento(falha(409, { message: 'O valor excede o saldo restante.' }), 'pagar')).toBe(
      'O valor excede o saldo restante.',
    );
    expect(mensagemDeErroLancamento(falha(409))).toContain('conflita');
    expect(mensagemDeErroLancamento(falha(400, { message: 'Dados inválidos.' }), 'salvar')).toBe('Dados inválidos.');
    expect(mensagemDeErroLancamento(falha(400), 'salvar')).toContain('Verifique os dados');
    expect(mensagemDeErroLancamento(falha(400), 'carregar')).toContain('filtros');
  });
});

describe('Idempotency-Key helpers', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('generates v4 UUIDs, also where crypto.randomUUID is unavailable (plain http)', () => {
    expect(gerarUuid()).toMatch(UUID);
    const original = globalThis.crypto;
    vi.stubGlobal('crypto', { getRandomValues: original.getRandomValues.bind(original) });
    const a = gerarUuid();
    const b = gerarUuid();
    expect(a).toMatch(UUID);
    expect(a).not.toBe(b);
  });

  it('reuses the key while the operation is the same and renews it when it changes or completes', () => {
    const chave = new ChaveIdempotente();
    const k1 = chave.obter('a');

    expect(chave.obter('a')).toBe(k1); // retry of the same operation
    const k2 = chave.obter('b'); // different data: a new logical operation
    expect(k2).not.toBe(k1);

    chave.concluir();
    expect(chave.obter('b')).not.toBe(k2);
  });
});
