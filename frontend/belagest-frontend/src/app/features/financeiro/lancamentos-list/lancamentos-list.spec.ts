import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { Lancamento } from '../financeiro.model';
import { LancamentosList } from './lancamentos-list';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const LISTA = `${API}/api/lancamentos`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const AGORA = new Date('2026-12-10T15:00:00Z'); // 10/12/2026 em São Paulo

const lancamento = (id: number, extra: Partial<Lancamento> = {}): Lancamento => ({
  id,
  tipo: 'RECEITA',
  status: 'PENDENTE',
  categoriaId: 1,
  categoriaNome: 'Serviços',
  agendamentoId: null,
  clienteId: null,
  clienteNome: null,
  descricao: `Lançamento ${id}`,
  valor: 150.5,
  dataVencimento: '2026-12-20',
  dataPagamento: null,
  formaPagamento: null,
  motivoCancelamento: null,
  dataCancelamento: null,
  observacoes: null,
  dataCriacao: '2026-12-01T10:00:00-03:00',
  dataAtualizacao: '2026-12-01T10:00:00-03:00',
  origemId: null,
  corrigeId: null,
  despesaRecorrenteId: null,
  competencia: null,
  ...extra,
});

const pagina = (conteudo: Lancamento[], extra: Record<string, number> = {}) => ({
  conteudo,
  pagina: 0,
  tamanho: 20,
  totalElementos: conteudo.length,
  totalPaginas: 1,
  ...extra,
});

const categorias = [
  { id: 1, nome: 'Serviços', tipo: 'RECEITA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 2, nome: 'Aluguel', tipo: 'DESPESA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 3, nome: 'Antiga', tipo: 'DESPESA', ativa: false, dataCriacao: '', dataAtualizacao: '' },
];
const clientes = [
  { id: 7, nome: 'Carla', telefone: '1', email: null, dataNascimento: null, observacoes: null, dataCriacao: '', dataAtualizacao: '' },
];
const erro = (status: number, body: unknown = null) => ({ status, statusText: 'Error', body });
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

describe('LancamentosList', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const open = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos', LancamentosList);
  };
  /** The listing request whose query string is exactly `esperado`. */
  const reqLista = (esperado: Record<string, string>): TestRequest =>
    http.expectOne((r) => {
      if (r.url !== LISTA) return false;
      const chaves = r.params.keys().sort();
      return (
        JSON.stringify(chaves) === JSON.stringify(Object.keys(esperado).sort()) &&
        chaves.every((k) => r.params.get(k) === esperado[k])
      );
    });
  const base = { pagina: '0', tamanho: '20' };
  const responderReferencias = () => {
    http.expectOne((r) => r.url === `${API}/api/categorias-financeiras` && r.params.get('incluirInativas') === 'true').flush(categorias);
    http.expectOne(`${API}/api/clientes`).flush(clientes);
  };
  const iniciar = async (itens: Lancamento[] = [lancamento(1)], extra: Record<string, number> = {}) => {
    await open();
    responderReferencias();
    reqLista(base).flush(pagina(itens, extra));
    harness.detectChanges();
  };
  const definir = (id: string, valor: string) => {
    const campo = el().querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    campo.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const botao = (texto: string | RegExp) =>
    Array.from(el().querySelectorAll('button, a.btn')).find((b) =>
      typeof texto === 'string' ? b.textContent?.trim() === texto : texto.test(b.textContent ?? ''),
    ) as HTMLElement;
  const clicar = (e: Element) => {
    (e as HTMLElement).click();
    harness.detectChanges();
  };
  const filtrar = () => clicar(botao('Filtrar'));
  const item = (id: number) => el().querySelector<HTMLElement>(`[data-lancamento="${id}"]`)!;
  const acoesDe = (id: number) =>
    Array.from(item(id).querySelectorAll('.item__acoes > *')).map((a) => normalizar(a.textContent));

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'financeiro/lancamentos', component: LancamentosList },
          { path: 'financeiro/lancamentos/novo', component: Stub },
          { path: 'financeiro/lancamentos/:id', component: Stub },
          { path: 'login', component: Stub },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  describe('listing', () => {
    it('loads the first page (zero-based) with the page size and no filters', async () => {
      await iniciar();
      expect(el().querySelectorAll('.item')).toHaveLength(1);
    });

    it('shows the fields of each entry formatted for Brazil, with text marks for type and status', async () => {
      await iniciar([
        lancamento(1, { clienteNome: 'Carla', agendamentoId: 12, categoriaNome: 'Serviços' }),
        lancamento(2, {
          tipo: 'DESPESA',
          status: 'PAGO',
          valor: 1234.5,
          dataVencimento: null,
          dataPagamento: '2026-12-05',
          formaPagamento: 'CARTAO_CREDITO',
        }),
        lancamento(3, { tipo: 'ESTORNO', status: 'CANCELADO' }),
      ]);

      const meta = (id: number) =>
        Object.fromEntries(
          Array.from(item(id).querySelectorAll('.item__meta > div')).map((d) => [
            normalizar(d.querySelector('dt')!.textContent),
            normalizar(d.querySelector('dd')!.textContent),
          ]),
        );
      const um = normalizar(item(1).textContent);
      expect(um).toContain('Lançamento 1');
      expect(um).toContain('R$ 150,50');
      expect(um).toContain('Receita');
      expect(um).toContain('Pendente');
      expect(meta(1)).toEqual({
        Categoria: 'Serviços',
        Cliente: 'Carla',
        Agendamento: 'Nº 12',
        Vencimento: '20/12/2026',
        Pagamento: '—',
        Forma: '—',
      });
      const dois = normalizar(item(2).textContent);
      expect(dois).toContain('R$ 1.234,50');
      expect(dois).toContain('Despesa');
      expect(dois).toContain('Pago');
      expect(meta(2)).toEqual({
        Categoria: 'Serviços',
        Vencimento: '—',
        Pagamento: '05/12/2026',
        Forma: 'Cartão de crédito',
      });
      expect(normalizar(item(3).textContent)).toMatch(/Estorno.*Cancelado/);
      // Each chip has a symbol plus the text label
      expect(item(1).querySelectorAll('.chip [aria-hidden="true"]')).toHaveLength(2);
    });

    it('shows loading, then the empty state', async () => {
      await open();
      responderReferencias();
      expect(el().querySelector('[role="status"]')!.textContent).toContain('Carregando lançamentos');
      reqLista(base).flush(pagina([]));
      harness.detectChanges();
      expect(el().textContent).toContain('Nenhum lançamento por aqui');
    });

    it('shows an error with retry', async () => {
      await open();
      responderReferencias();
      reqLista(base).flush(null, erro(500));
      harness.detectChanges();
      expect(el().querySelector('[role="alert"]')!.textContent).toContain('Não foi possível carregar os lançamentos');
      expect(el().textContent).not.toContain('Exception');

      clicar(botao('Tentar novamente'));
      reqLista(base).flush(pagina([lancamento(1)]));
      harness.detectChanges();
      expect(item(1)).not.toBeNull();
    });
  });

  describe('pagination', () => {
    it('moves between zero-based pages and disables the unavailable direction', async () => {
      await iniciar([lancamento(1)], { totalPaginas: 3, totalElementos: 45 });
      expect(normalizar(el().querySelector('.paginacao__info')!.textContent)).toBe('Página 1 de 3');
      expect((botao('Anterior') as HTMLButtonElement).disabled).toBe(true);

      clicar(botao('Próxima'));
      reqLista({ ...base, pagina: '1' }).flush(pagina([lancamento(2)], { pagina: 1, totalPaginas: 3 }));
      harness.detectChanges();
      expect(normalizar(el().querySelector('.paginacao__info')!.textContent)).toBe('Página 2 de 3');

      clicar(botao('Próxima'));
      reqLista({ ...base, pagina: '2' }).flush(pagina([lancamento(3)], { pagina: 2, totalPaginas: 3 }));
      harness.detectChanges();
      expect((botao('Próxima') as HTMLButtonElement).disabled).toBe(true);

      clicar(botao('Anterior'));
      reqLista({ ...base, pagina: '1' }).flush(pagina([lancamento(2)], { pagina: 1, totalPaginas: 3 }));
    });

    it('returns to the first page when a filter changes', async () => {
      await iniciar([lancamento(1)], { totalPaginas: 3 });
      clicar(botao('Próxima'));
      reqLista({ ...base, pagina: '1' }).flush(pagina([lancamento(2)], { pagina: 1, totalPaginas: 3 }));
      harness.detectChanges();

      definir('f-status', 'PAGO');
      filtrar();
      reqLista({ ...base, status: 'PAGO' }).flush(pagina([]));
    });
  });

  describe('filters and sorting', () => {
    it.each([
      ['f-tipo', 'DESPESA', 'tipo'],
      ['f-status', 'PAGO', 'status'],
      ['f-categoria', '2', 'categoriaId'],
      ['f-cliente', '7', 'clienteId'],
      ['f-agendamento', '12', 'agendamentoId'],
      ['f-venc-ini', '2026-12-01', 'vencimentoInicio'],
      ['f-venc-fim', '2026-12-31', 'vencimentoFim'],
      ['f-pag-ini', '2026-11-01', 'pagamentoInicio'],
      ['f-pag-fim', '2026-11-30', 'pagamentoFim'],
    ])('filters by %s using the %s query parameter', async (id, valor, parametro) => {
      await iniciar();
      definir(id, valor);
      filtrar();
      reqLista({ ...base, [parametro]: valor }).flush(pagina([lancamento(1)]));
    });

    it('combines filters and sends the sort field with its direction', async () => {
      await iniciar();
      definir('f-tipo', 'RECEITA');
      definir('f-ordenar', 'valor');
      definir('f-direcao', 'desc');
      filtrar();
      reqLista({ ...base, tipo: 'RECEITA', ordenarPor: 'valor', direcao: 'desc' }).flush(pagina([]));
    });

    it('offers only the backend sort fields', async () => {
      await iniciar();
      const opcoes = Array.from(el().querySelectorAll<HTMLOptionElement>('#f-ordenar option')).map((o) => o.value);
      expect(opcoes).toEqual(['', 'dataVencimento', 'dataPagamento', 'valor', 'dataCriacao', 'id']);
    });

    it('does not repeat the request when the filters have not changed', async () => {
      await iniciar();
      filtrar();
      filtrar();
      http.expectNone((r) => r.url === LISTA);

      definir('f-status', 'PAGO');
      filtrar();
      reqLista({ ...base, status: 'PAGO' }).flush(pagina([]));
      filtrar();
      http.expectNone((r) => r.url === LISTA);
    });

    it('rejects an inverted range without calling the API', async () => {
      await iniciar();
      definir('f-venc-ini', '2026-12-31');
      definir('f-venc-fim', '2026-12-01');
      filtrar();
      http.expectNone((r) => r.url === LISTA);
      expect(el().querySelector('.form-error[role="alert"]')!.textContent).toContain('vencimento');

      definir('f-venc-ini', '2026-12-01');
      definir('f-pag-ini', '2026-12-10');
      definir('f-pag-fim', '2026-12-01');
      filtrar();
      http.expectNone((r) => r.url === LISTA);
      expect(el().querySelector('.form-error[role="alert"]')!.textContent).toContain('pagamento');
    });

    it('clears all filters and reloads the unfiltered list', async () => {
      await iniciar();
      definir('f-status', 'PAGO');
      definir('f-categoria', '2');
      filtrar();
      reqLista({ ...base, status: 'PAGO', categoriaId: '2' }).flush(pagina([]));
      harness.detectChanges();
      expect(el().textContent).toContain('Nenhum lançamento encontrado para estes filtros');

      clicar(botao('Limpar filtros'));
      reqLista(base).flush(pagina([lancamento(1)]));
      harness.detectChanges();
      expect((el().querySelector('#f-status') as HTMLSelectElement).value).toBe('');
      expect(el().querySelector('#f-categoria') as HTMLSelectElement).toHaveProperty('value', '');
    });

    it('labels every control and lists categories with their type', async () => {
      await iniciar();
      for (const id of ['f-tipo', 'f-status', 'f-categoria', 'f-cliente', 'f-agendamento', 'f-venc-ini', 'f-pag-fim', 'f-ordenar', 'f-direcao']) {
        expect(el().querySelector(`label[for="${id}"]`)).not.toBeNull();
      }
      const categoriasOpcoes = Array.from(el().querySelectorAll('#f-categoria option')).map((o) => normalizar(o.textContent));
      expect(categoriasOpcoes).toContain('Antiga (Despesa, inativa)');
    });
  });

  describe('actions by status', () => {
    it('offers edit, payment and cancellation only for pending entries', async () => {
      await iniciar([
        lancamento(1),
        lancamento(2, { status: 'PAGO', dataPagamento: '2026-12-01', formaPagamento: 'PIX' }),
        lancamento(3, { status: 'CANCELADO' }),
      ]);
      expect(acoesDe(1)).toEqual(['Detalhes', 'Editar', 'Registrar pagamento', 'Cancelar']);
      expect(acoesDe(2)).toEqual(['Detalhes']);
      expect(acoesDe(3)).toEqual(['Detalhes']);
    });
  });

  describe('cancellation', () => {
    it('asks for confirmation before calling the API and can be dismissed', async () => {
      await iniciar();
      clicar(item(1).querySelector<HTMLElement>('button.btn--danger')!);
      http.expectNone((r) => r.url.includes('cancelamento'));
      expect(el().textContent).toContain('Esta ação não pode ser desfeita');

      clicar(botao('Voltar'));
      expect(el().querySelector('.painel')).toBeNull();
    });

    it('cancels with the optional reason, refreshes the list and confirms', async () => {
      await iniciar();
      clicar(item(1).querySelector<HTMLElement>('button.btn--danger')!);
      definir('motivo-1', '  desistiu  ');
      clicar(botao('Confirmar cancelamento'));

      const req = http.expectOne(`${LISTA}/1/cancelamento`);
      expect(req.request.method).toBe('PATCH');
      expect(req.request.body).toEqual({ motivo: 'desistiu' });
      req.flush(lancamento(1, { status: 'CANCELADO' }));
      reqLista(base).flush(pagina([lancamento(1, { status: 'CANCELADO' })]));
      harness.detectChanges();

      expect(el().querySelector('.success')!.textContent).toContain('Lançamento cancelado');
      expect(acoesDe(1)).toEqual(['Detalhes']);
    });

    it('works without a reason (no body) and ignores a second click while processing', async () => {
      await iniciar();
      clicar(item(1).querySelector<HTMLElement>('button.btn--danger')!);
      const confirmar = botao('Confirmar cancelamento');
      clicar(confirmar);
      clicar(botao('Cancelando…'));

      const req = http.expectOne(`${LISTA}/1/cancelamento`);
      expect(req.request.body).toBeNull();
      req.flush(lancamento(1, { status: 'CANCELADO' }));
      reqLista(base).flush(pagina([]));
    });

    it('shows a clear message on conflict and keeps the confirmation open', async () => {
      await iniciar();
      clicar(item(1).querySelector<HTMLElement>('button.btn--danger')!);
      clicar(botao('Confirmar cancelamento'));
      http
        .expectOne(`${LISTA}/1/cancelamento`)
        .flush(
          { message: 'Somente lançamentos pendentes podem ser alterados (status atual: PAGO).' },
          { status: 409, statusText: 'Conflict' },
        );
      harness.detectChanges();

      expect(el().querySelector('.painel .alert')!.textContent).toContain('Somente lançamentos pendentes');
      expect(botao('Confirmar cancelamento')).toBeDefined();
    });
  });

  describe('payment', () => {
    const abrir = () => clicar(item(1).querySelector<HTMLElement>('.item__acoes button:not(.btn--danger)')!);

    it('requires a payment method and does not accept a future date', async () => {
      await iniciar();
      abrir();
      expect((el().querySelector('#pag-data-1') as HTMLInputElement).value).toBe('2026-12-10');

      clicar(botao('Confirmar pagamento'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('forma de pagamento');

      definir('pag-forma-1', 'PIX');
      definir('pag-data-1', '2026-12-11');
      clicar(botao('Confirmar pagamento'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('não pode estar no futuro');

      definir('pag-data-1', '');
      clicar(botao('Confirmar pagamento'));
      expect(el().querySelector('.painel .form-error')!.textContent).toContain('Informe a data');
      http.expectNone((r) => r.url.includes('pagamento'));
    });

    it('pays the whole entry with a UUID Idempotency-Key and refreshes the list', async () => {
      await iniciar();
      abrir();
      expect(el().querySelector('.painel')!.textContent).toContain('Pagamentos parciais são lançamentos separados');
      definir('pag-forma-1', 'CARTAO_CREDITO');
      definir('pag-data-1', '2026-12-09');
      clicar(botao('Confirmar pagamento'));

      const req = http.expectOne(`${LISTA}/1/pagamento`);
      expect(req.request.method).toBe('PATCH');
      expect(req.request.body).toEqual({ dataPagamento: '2026-12-09', formaPagamento: 'CARTAO_CREDITO' });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(lancamento(1, { status: 'PAGO', dataPagamento: '2026-12-09', formaPagamento: 'CARTAO_CREDITO' }));
      reqLista(base).flush(
        pagina([lancamento(1, { status: 'PAGO', dataPagamento: '2026-12-09', formaPagamento: 'CARTAO_CREDITO' })]),
      );
      harness.detectChanges();

      expect(el().querySelector('.success')!.textContent).toContain('Pagamento registrado');
      expect(normalizar(item(1).textContent)).toContain('Pago');
      expect(acoesDe(1)).toEqual(['Detalhes']);
    });

    it('reuses the same key when retrying the same payment after an uncertain failure', async () => {
      await iniciar();
      abrir();
      definir('pag-forma-1', 'PIX');
      clicar(botao('Confirmar pagamento'));
      const primeira = http.expectOne(`${LISTA}/1/pagamento`);
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.error(new ProgressEvent('error')); // network failure: outcome unknown
      harness.detectChanges();
      expect(el().querySelector('.painel .alert')!.textContent).toContain('conectar ao servidor');

      clicar(botao('Confirmar pagamento'));
      const segunda = http.expectOne(`${LISTA}/1/pagamento`);
      expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);

      segunda.error(new ProgressEvent('error'));
      harness.detectChanges();
      // Changing the data makes it a different operation: a new key
      definir('pag-forma-1', 'DINHEIRO');
      clicar(botao('Confirmar pagamento'));
      const terceira = http.expectOne(`${LISTA}/1/pagamento`);
      expect(terceira.request.headers.get('Idempotency-Key')).not.toBe(chave);
      terceira.error(new ProgressEvent('error'));
    });

    it('uses a new key for a new payment after a successful one', async () => {
      await iniciar([lancamento(1), lancamento(2)]);
      abrir();
      definir('pag-forma-1', 'PIX');
      clicar(botao('Confirmar pagamento'));
      const a = http.expectOne(`${LISTA}/1/pagamento`);
      const chaveA = a.request.headers.get('Idempotency-Key');
      a.flush(lancamento(1, { status: 'PAGO' }));
      reqLista(base).flush(pagina([lancamento(1, { status: 'PAGO' }), lancamento(2)]));
      harness.detectChanges();

      clicar(item(2).querySelector<HTMLElement>('.item__acoes button:not(.btn--danger)')!);
      definir('pag-forma-2', 'PIX');
      clicar(botao('Confirmar pagamento'));
      const b = http.expectOne(`${LISTA}/2/pagamento`);
      expect(b.request.headers.get('Idempotency-Key')).not.toBe(chaveA);
      b.error(new ProgressEvent('error'));
    });

    it('sends a single request when the button is pressed twice', async () => {
      await iniciar();
      abrir();
      definir('pag-forma-1', 'PIX');
      clicar(botao('Confirmar pagamento'));
      clicar(botao('Registrando…'));
      const req = http.expectOne(`${LISTA}/1/pagamento`);
      req.flush(lancamento(1, { status: 'PAGO' }));
      reqLista(base).flush(pagina([]));
    });

    it('shows the appointment balance conflict message from the backend', async () => {
      await iniciar();
      abrir();
      definir('pag-forma-1', 'PIX');
      clicar(botao('Confirmar pagamento'));
      http
        .expectOne(`${LISTA}/1/pagamento`)
        .flush(
          { message: 'O valor excede o saldo restante do agendamento (R$ 50.00).' },
          { status: 409, statusText: 'Conflict' },
        );
      harness.detectChanges();

      expect(el().querySelector('.painel .alert')!.textContent).toContain('excede o saldo restante');
      expect(item(1).querySelector('.painel')).not.toBeNull();
    });
  });
});
