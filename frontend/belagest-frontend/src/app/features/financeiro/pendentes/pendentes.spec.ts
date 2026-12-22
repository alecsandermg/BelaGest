import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { Lancamento, Vencimento } from '../financeiro.model';
import { Pendentes } from './pendentes';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const LANC = `${API}/api/lancamentos`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

const resumo = {
  inicio: '2026-12-01',
  fim: '2026-12-31',
  receitaBruta: 0,
  despesasOperacionais: 0,
  estornos: 0,
  resultadoLiquido: 0,
  aReceberPendente: 1200.5,
  aPagarPendente: 800,
  aReceberVencido: 300,
  aPagarVencido: 90.25,
};

const lancamento = (id: number, tipo: 'RECEITA' | 'DESPESA', extra: Partial<Lancamento> = {}): Lancamento => ({
  id,
  tipo,
  status: 'PENDENTE',
  categoriaId: 1,
  categoriaNome: tipo === 'RECEITA' ? 'Serviços' : 'Aluguel',
  agendamentoId: null,
  clienteId: null,
  clienteNome: null,
  descricao: `Item ${id}`,
  valor: 100,
  dataVencimento: '2026-12-20',
  dataPagamento: null,
  formaPagamento: null,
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
const pagina = (conteudo: Lancamento[], extra: Record<string, number> = {}) => ({
  conteudo,
  pagina: 0,
  tamanho: 20,
  totalElementos: conteudo.length,
  totalPaginas: 1,
  ...extra,
});

describe.each([
  ['a-receber', 'RECEITA', 'Contas a receber', 'Registrar recebimento'],
  ['a-pagar', 'DESPESA', 'Contas a pagar', 'Registrar pagamento'],
] as const)('Pendentes (%s)', (caminho, tipo, titulo, rotuloPagar) => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement as HTMLElement;
  const rota = `/financeiro/${caminho}`;
  const URL = `${LANC}/${caminho}`;
  const item = (id: number) => el().querySelector<HTMLElement>(`[data-lancamento="${id}"]`)!;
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
  const reqLista = (esperado: Record<string, string>): TestRequest =>
    http.expectOne((r) => {
      if (r.url !== URL) return false;
      const chaves = r.params.keys().sort();
      return (
        JSON.stringify(chaves) === JSON.stringify(Object.keys(esperado).sort()) &&
        chaves.every((k) => r.params.get(k) === esperado[k])
      );
    });
  const base = { pagina: '0', tamanho: '20' };
  const reqResumo = () =>
    http.expectOne((r) => r.url === `${LANC}/resumo` && r.params.get('inicio') === '2026-12-01' && r.params.get('fim') === '2026-12-31');
  const iniciar = async (itens: Lancamento[] = [lancamento(1, tipo)], extra: Record<string, number> = {}) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(rota);
    http.expectOne((r) => r.url === `${API}/api/categorias-financeiras` && r.params.get('tipo') === tipo).flush([
      { id: 1, nome: tipo === 'RECEITA' ? 'Serviços' : 'Aluguel', tipo, ativa: true, dataCriacao: '', dataAtualizacao: '' },
    ]);
    if (tipo === 'RECEITA') {
      http.expectOne(`${API}/api/clientes`).flush([
        { id: 7, nome: 'Carla', telefone: '1', email: null, dataNascimento: null, observacoes: null, dataCriacao: '', dataAtualizacao: '' },
      ]);
    }
    reqResumo().flush(resumo);
    reqLista(base).flush(pagina(itens, extra));
    harness.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-10T15:00:00Z'));
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'financeiro/a-receber', component: Pendentes, data: { tipo: 'RECEITA' } },
          { path: 'financeiro/a-pagar', component: Pendentes, data: { tipo: 'DESPESA' } },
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

  it('loads the first page of pending entries and the backend totals, each endpoint once', async () => {
    await iniciar();
    expect(el().querySelector('h2')!.textContent).toBe(titulo);
    const aberto = tipo === 'RECEITA' ? 'R$ 1.200,50' : 'R$ 800,00';
    const vencido = tipo === 'RECEITA' ? 'R$ 300,00' : 'R$ 90,25';
    expect(normalizar(el().querySelector('[data-total="aberto"]')!.textContent)).toBe(aberto);
    expect(normalizar(el().querySelector('[data-total="vencido"]')!.textContent)).toBe(vencido);
  });

  it('shows amount, due date, category, a due-situation label, and customer and appointment when present', async () => {
    await iniciar([
      lancamento(1, tipo, { dataVencimento: '2026-12-01', valor: 1234.5, clienteNome: 'Carla', agendamentoId: 12 }),
      lancamento(2, tipo, { dataVencimento: '2026-12-10' }),
      lancamento(3, tipo, { dataVencimento: '2026-12-31' }),
    ]);
    const meta = (id: number) =>
      Object.fromEntries(
        Array.from(item(id).querySelectorAll('.item__meta > div')).map((d) => [
          normalizar(d.querySelector('dt')!.textContent),
          normalizar(d.querySelector('dd')!.textContent),
        ]),
      );
    expect(normalizar(item(1).textContent)).toContain('R$ 1.234,50');
    expect(normalizar(item(1).querySelector('.chip')!.textContent)).toContain('Vencido');
    expect(normalizar(item(2).querySelector('.chip')!.textContent)).toContain('Vence hoje');
    expect(normalizar(item(3).querySelector('.chip')!.textContent)).toContain('A vencer');
    expect(meta(1)).toEqual({
      Categoria: tipo === 'RECEITA' ? 'Serviços' : 'Aluguel',
      Cliente: 'Carla',
      Agendamento: 'Nº 12',
      Vencimento: '01/12/2026',
    });
    expect(meta(2)['Cliente']).toBeUndefined();
    expect(item(1).querySelector('a[href="/financeiro/lancamentos/1"]')).not.toBeNull();
  });

  it('filters by due situation using the vencimento parameter and returns to the first page', async () => {
    await iniciar([lancamento(1, tipo)], { totalPaginas: 3 });
    clicar(botao('Próxima'));
    reqLista({ ...base, pagina: '1' }).flush(pagina([lancamento(2, tipo)], { pagina: 1, totalPaginas: 3 }));
    harness.detectChanges();

    for (const [rotulo, valor] of [['Vencidas', 'VENCIDO'], ['Vencem hoje', 'HOJE'], ['Futuras', 'FUTURO']] as [string, Vencimento][]) {
      clicar(botao(rotulo));
      reqLista({ ...base, vencimento: valor }).flush(pagina([]));
      harness.detectChanges();
      expect(botao(rotulo).getAttribute('aria-pressed')).toBe('true');
    }
    clicar(botao('Todas'));
    reqLista(base).flush(pagina([lancamento(1, tipo)]));
  });

  it('does not repeat the request for the same selection', async () => {
    await iniciar();
    clicar(botao('Todas'));
    clicar(el().querySelector('button[type="submit"]')!);
    http.expectNone((r) => r.url === URL);
  });

  it('filters by category (and by customer on receivables) and can clear the filters', async () => {
    await iniciar();
    definir('p-categoria', '1');
    clicar(el().querySelector('button[type="submit"]')!);
    reqLista({ ...base, categoriaId: '1' }).flush(pagina([]));
    harness.detectChanges();
    expect(el().textContent).toContain(titulo === 'Contas a receber' ? 'Nenhuma conta a receber' : 'Nenhuma conta a pagar');

    if (tipo === 'RECEITA') {
      definir('p-cliente', '7');
      clicar(el().querySelector('button[type="submit"]')!);
      reqLista({ ...base, categoriaId: '1', clienteId: '7' }).flush(pagina([]));
    } else {
      expect(el().querySelector('#p-cliente')).toBeNull();
    }
    clicar(botao('Limpar filtros'));
    reqLista(base).flush(pagina([lancamento(1, tipo)]));
  });

  it('moves between zero-based pages', async () => {
    await iniciar([lancamento(1, tipo)], { totalPaginas: 2 });
    expect(normalizar(el().querySelector('.paginacao__info')!.textContent)).toBe('Página 1 de 2');
    expect(botao('Anterior').disabled).toBe(true);
    clicar(botao('Próxima'));
    reqLista({ ...base, pagina: '1' }).flush(pagina([lancamento(2, tipo)], { pagina: 1, totalPaginas: 2 }));
    harness.detectChanges();
    expect(botao('Próxima').disabled).toBe(true);
    expect(botao('Anterior').disabled).toBe(false);
  });

  it('shows empty and error states with retry', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(rota);
    http.expectOne((r) => r.url.includes('categorias-financeiras')).flush([]);
    if (tipo === 'RECEITA') http.expectOne(`${API}/api/clientes`).flush([]);
    http.expectOne((r) => r.url === `${LANC}/resumo`).flush(null, { status: 500, statusText: 'Error' });
    expect(el().textContent).toContain('Carregando');
    reqLista(base).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().textContent).toContain('Não foi possível carregar os totais');
    expect(normalizar(el().querySelector('[data-total="aberto"]')!.textContent)).toBe('—');
    expect(el().querySelector('.state--error')!.textContent).toContain('Não foi possível carregar os lançamentos');

    clicar(botao('Tentar novamente'));
    http.expectOne((r) => r.url === `${LANC}/resumo`).flush(resumo);
    reqLista(base).flush(pagina([]));
    harness.detectChanges();
    expect(el().querySelector('.state__title')!.textContent).toContain('Nenhuma conta');
  });

  it('pays through the shared panel with a UUID key, refreshes the list and the totals', async () => {
    await iniciar();
    clicar(item(1).querySelector('button.btn--primary')!);
    expect(botao(rotuloPagar)).toBeUndefined(); // the action is replaced by the panel
    definir('pag-forma-1', 'PIX');
    clicar(botao('Confirmar pagamento'));

    const req = http.expectOne(`${LANC}/1/pagamento`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ dataPagamento: '2026-12-10', formaPagamento: 'PIX' });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
    req.flush(lancamento(1, tipo, { status: 'PAGO' }));
    reqResumo().flush({ ...resumo, aReceberPendente: 0, aPagarPendente: 0 });
    reqLista(base).flush(pagina([]));
    harness.detectChanges();
    expect(el().querySelector('.success')!.textContent).toMatch(/registrado com sucesso/);
    expect(el().querySelector('app-pagamento-painel')).toBeNull();
  });

  it('keeps the same Idempotency-Key when the same payment is retried after a network error, even after reopening the panel', async () => {
    await iniciar();
    clicar(item(1).querySelector('button.btn--primary')!);
    definir('pag-forma-1', 'PIX');
    clicar(botao('Confirmar pagamento'));
    const primeira = http.expectOne(`${LANC}/1/pagamento`);
    const chave = primeira.request.headers.get('Idempotency-Key');
    primeira.error(new ProgressEvent('error'));
    harness.detectChanges();
    expect(el().querySelector('.painel .alert')!.textContent).toContain('conectar ao servidor');

    clicar(botao('Voltar'));
    clicar(item(1).querySelector('button.btn--primary')!);
    definir('pag-forma-1', 'PIX');
    clicar(botao('Confirmar pagamento'));
    const segunda = http.expectOne(`${LANC}/1/pagamento`);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
    segunda.error(new ProgressEvent('error'));
  });

  it('shows the appointment balance conflict and does not offer edit or cancel actions', async () => {
    await iniciar();
    expect(Array.from(item(1).querySelectorAll('.item__acoes > *')).map((a) => normalizar(a.textContent))).toEqual(['Detalhes', rotuloPagar]);
    clicar(item(1).querySelector('button.btn--primary')!);
    definir('pag-forma-1', 'PIX');
    clicar(botao('Confirmar pagamento'));
    http.expectOne(`${LANC}/1/pagamento`).flush({ message: 'O valor excede o saldo restante do agendamento (R$ 50.00).' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(el().querySelector('.painel .alert')!.textContent).toContain('excede o saldo restante');
    expect(item(1).querySelector('app-pagamento-painel')).not.toBeNull();
  });

  it('rejects a payment without method or with a future date, calling nothing', async () => {
    await iniciar();
    clicar(item(1).querySelector('button.btn--primary')!);
    clicar(botao('Confirmar pagamento'));
    expect(el().querySelector('.painel .form-error')!.textContent).toContain('forma de pagamento');
    definir('pag-forma-1', 'PIX');
    definir('pag-data-1', '2026-12-11');
    clicar(botao('Confirmar pagamento'));
    expect(el().querySelector('.painel .form-error')!.textContent).toContain('futuro');
    http.expectNone((r) => r.url.includes('pagamento'));
  });
});
