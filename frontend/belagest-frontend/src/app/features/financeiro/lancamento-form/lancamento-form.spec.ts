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
import { LancamentoForm } from './lancamento-form';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const LISTA = `${API}/api/lancamentos`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const AGORA = new Date('2026-12-10T15:00:00Z'); // 10/12/2026 em São Paulo

const categorias = [
  { id: 1, nome: 'Serviços', tipo: 'RECEITA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 2, nome: 'Aluguel', tipo: 'DESPESA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 3, nome: 'Antiga receita', tipo: 'RECEITA', ativa: false, dataCriacao: '', dataAtualizacao: '' },
  { id: 4, nome: 'Energia', tipo: 'DESPESA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
];
const clientes = [
  { id: 7, nome: 'Carla', telefone: '1', email: null, dataNascimento: null, observacoes: null, dataCriacao: '', dataAtualizacao: '' },
];
const agendamento = (id: number, status: string) => ({
  id,
  clienteId: 7,
  clienteNome: 'Carla',
  dataHoraInicio: '2026-12-12T13:00:00-03:00',
  dataHoraFim: '2026-12-12T14:00:00-03:00',
  status,
  precoTotal: 200,
  servicos: [],
});

const lancamento = (extra: Partial<Lancamento> = {}): Lancamento => ({
  id: 5,
  tipo: 'RECEITA',
  status: 'PENDENTE',
  categoriaId: 1,
  categoriaNome: 'Serviços',
  agendamentoId: null,
  clienteId: 7,
  clienteNome: 'Carla',
  descricao: 'Atendimento',
  valor: 120,
  dataVencimento: '2026-12-20',
  dataPagamento: null,
  formaPagamento: null,
  motivoCancelamento: null,
  dataCancelamento: null,
  observacoes: 'obs',
  dataCriacao: '',
  dataAtualizacao: '',
  origemId: null,
  corrigeId: null,
  despesaRecorrenteId: null,
  competencia: null,
  ...extra,
});

const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

describe('LancamentoForm', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const campo = (id: string) => el().querySelector<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(`#${id}`);
  const definir = (id: string, valor: string) => {
    const c = campo(id)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const radio = (name: string, valor: string) => {
    const r = el().querySelector<HTMLInputElement>(`input[type="radio"][formcontrolname="${name}"][value="${valor}"]`)!;
    r.click();
    harness.detectChanges();
  };
  const opcoes = (id: string) =>
    Array.from(el().querySelectorAll<HTMLOptionElement>(`#${id} option`))
      .map((o) => normalizar(o.textContent))
      .filter((t) => t !== 'Selecione');
  const enviar = () => {
    el().querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    harness.detectChanges();
  };
  const erros = () => Array.from(el().querySelectorAll('.form-error')).map((e) => normalizar(e.textContent));

  const abrirNovo = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos/novo', LancamentoForm);
    http.expectOne((r) => r.url === `${API}/api/categorias-financeiras`).flush(categorias);
    http.expectOne(`${API}/api/clientes`).flush(clientes);
    http
      .expectOne((r) => r.url === `${API}/api/agendamentos`)
      .flush([agendamento(10, 'AGENDADO'), agendamento(11, 'CANCELADO'), agendamento(12, 'CONFIRMADO')]);
    harness.detectChanges();
  };
  const abrirEdicao = async (l: Lancamento) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos/5/editar', LancamentoForm);
    http.expectOne((r) => r.url === `${API}/api/categorias-financeiras`).flush(categorias);
    http.expectOne(`${LISTA}/5`).flush(l);
    if (l.tipo === 'RECEITA' && l.agendamentoId === null && l.status === 'PENDENTE') {
      http.expectOne(`${API}/api/clientes`).flush(clientes);
    }
    harness.detectChanges();
  };
  const preencherBasico = (categoria: string) => {
    definir('descricao', '  Corte de cabelo ');
    definir('valor', '99.9');
    definir('categoriaId', categoria);
  };
  const post = (): TestRequest => http.expectOne((r) => r.url === LISTA && r.method === 'POST');

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'financeiro/lancamentos/novo', component: LancamentoForm },
          { path: 'financeiro/lancamentos/:id/editar', component: LancamentoForm },
          { path: 'financeiro/lancamentos/:id', component: Stub },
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

  describe('creation', () => {
    it('creates RECEITA/PENDENTE without payment data or Idempotency-Key', async () => {
      await abrirNovo();
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      definir('observacoes', ' nota ');
      enviar();

      const req = post();
      expect(req.request.body).toEqual({
        tipo: 'RECEITA',
        status: 'PENDENTE',
        categoriaId: 1,
        descricao: 'Corte de cabelo',
        valor: 99.9,
        dataVencimento: '2026-12-20',
        observacoes: 'nota',
      });
      expect(req.request.headers.has('Idempotency-Key')).toBe(false);
      req.flush(lancamento({ id: 9 }));
      await harness.fixture.whenStable();
      expect(router.url).toBe('/financeiro/lancamentos/9');
    });

    it('creates RECEITA/PAGO with payment data and a UUID Idempotency-Key', async () => {
      await abrirNovo();
      radio('status', 'PAGO');
      preencherBasico('1');
      definir('formaPagamento', 'CARTAO_CREDITO');
      definir('dataPagamento', '2026-12-09');
      enviar();

      const req = post();
      expect(req.request.body).toEqual({
        tipo: 'RECEITA',
        status: 'PAGO',
        categoriaId: 1,
        descricao: 'Corte de cabelo',
        valor: 99.9,
        dataPagamento: '2026-12-09',
        formaPagamento: 'CARTAO_CREDITO',
      });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(lancamento({ id: 9, status: 'PAGO' }));
    });

    it('creates DESPESA/PENDENTE: no customer or appointment, only expense categories', async () => {
      await abrirNovo();
      radio('tipo', 'DESPESA');
      expect(el().querySelector('fieldset legend')!.textContent).toContain('Tipo');
      expect(el().textContent).not.toContain('Vincular a');
      expect(opcoes('categoriaId')).toEqual(['Aluguel', 'Energia']);
      preencherBasico('2');
      definir('dataVencimento', '2026-12-25');
      enviar();

      const req = post();
      expect(req.request.body).toEqual({
        tipo: 'DESPESA',
        status: 'PENDENTE',
        categoriaId: 2,
        descricao: 'Corte de cabelo',
        valor: 99.9,
        dataVencimento: '2026-12-25',
      });
      expect(req.request.headers.has('Idempotency-Key')).toBe(false);
      req.flush(lancamento({ id: 9, tipo: 'DESPESA' }));
    });

    it('creates DESPESA/PAGO with the optional due date and a key', async () => {
      await abrirNovo();
      radio('tipo', 'DESPESA');
      radio('status', 'PAGO');
      preencherBasico('4');
      definir('formaPagamento', 'PIX');
      enviar();

      const req = post();
      expect(req.request.body).toEqual({
        tipo: 'DESPESA',
        status: 'PAGO',
        categoriaId: 4,
        descricao: 'Corte de cabelo',
        valor: 99.9,
        dataPagamento: '2026-12-10', // default: today
        formaPagamento: 'PIX',
      });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(lancamento({ id: 9, tipo: 'DESPESA', status: 'PAGO' }));
    });

    it('does not offer ESTORNO or CANCELADO', async () => {
      await abrirNovo();
      const valores = Array.from(el().querySelectorAll<HTMLInputElement>('input[type="radio"]')).map((r) => r.value);
      expect(valores).toEqual(['RECEITA', 'DESPESA', 'PENDENTE', 'PAGO', 'NENHUM', 'CLIENTE', 'AGENDAMENTO']);
    });

    it('lists only active categories of the selected type and resets the choice when the type changes', async () => {
      await abrirNovo();
      expect(opcoes('categoriaId')).toEqual(['Serviços']); // inactive revenue category hidden
      definir('categoriaId', '1');
      radio('tipo', 'DESPESA');
      expect((campo('categoriaId') as HTMLSelectElement).value).toBe('');
    });

    it('validates required fields and does not call the API', async () => {
      await abrirNovo();
      enviar();
      http.expectNone((r) => r.url === LISTA);
      expect(erros()).toEqual([
        'A descrição é obrigatória.',
        'O valor é obrigatório.',
        'Selecione uma categoria.',
        'A data de vencimento é obrigatória.',
      ]);
      expect(campo('descricao')!.getAttribute('aria-invalid')).toBe('true');
      expect(campo('descricao')!.getAttribute('aria-describedby')).toBe('descricao-erro');
    });

    it('validates amount format and field lengths', async () => {
      await abrirNovo();
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      definir('valor', '0');
      definir('descricao', 'x'.repeat(151));
      enviar();
      expect(erros()).toEqual([
        'A descrição deve ter no máximo 150 caracteres.',
        'Informe um valor maior que zero, com até 8 dígitos inteiros e 2 casas decimais.',
      ]);
      definir('valor', '1.005');
      expect(erros()).toContain('Informe um valor maior que zero, com até 8 dígitos inteiros e 2 casas decimais.');
      http.expectNone((r) => r.url === LISTA);
    });

    it('requires payment date and method for PAGO, makes the due date optional and blocks future dates', async () => {
      await abrirNovo();
      radio('status', 'PAGO');
      preencherBasico('1');
      expect(el().querySelector('label[for="dataVencimento"]')!.textContent).not.toContain('*');
      definir('dataPagamento', '');
      enviar();
      expect(erros()).toEqual(['A data do pagamento é obrigatória.', 'Selecione a forma de pagamento.']);

      definir('dataPagamento', '2026-12-11');
      definir('formaPagamento', 'PIX');
      enviar();
      expect(erros()).toEqual(['A data do pagamento não pode estar no futuro.']);
      expect((campo('dataPagamento') as HTMLInputElement).max).toBe('2026-12-10');
      http.expectNone((r) => r.url === LISTA);
    });

    it('does not send payment data when the entry stays pending, even after toggling to PAGO and back', async () => {
      await abrirNovo();
      radio('status', 'PAGO');
      definir('formaPagamento', 'PIX');
      radio('status', 'PENDENTE');
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      enviar();
      const body = post().request.body;
      expect(body).not.toHaveProperty('dataPagamento');
      expect(body).not.toHaveProperty('formaPagamento');
      http.match(() => true);
    });
  });

  describe('customer and appointment', () => {
    it('offers customers, and only non-cancelled appointments', async () => {
      await abrirNovo();
      radio('vinculo', 'CLIENTE');
      expect(opcoes('clienteId')).toEqual(['Carla']);
      radio('vinculo', 'AGENDAMENTO');
      const ags = opcoes('agendamentoId');
      expect(ags).toHaveLength(2);
      expect(ags.every((a) => a.includes('Carla') && a.includes('R$ 200,00'))).toBe(true);
    });

    it('sends clienteId for a standalone customer and never an appointment with it', async () => {
      await abrirNovo();
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      radio('vinculo', 'CLIENTE');
      definir('clienteId', '7');
      enviar();
      const body = post().request.body;
      expect(body.clienteId).toBe(7);
      expect(body).not.toHaveProperty('agendamentoId');
      http.match(() => true);
    });

    it('sends only agendamentoId when an appointment is chosen (customer comes from the backend)', async () => {
      await abrirNovo();
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      radio('vinculo', 'CLIENTE');
      definir('clienteId', '7');
      radio('vinculo', 'AGENDAMENTO'); // switching clears the customer
      definir('agendamentoId', '10');
      enviar();
      const body = post().request.body;
      expect(body.agendamentoId).toBe(10);
      expect(body).not.toHaveProperty('clienteId');
      http.match(() => true);
    });

    it('requires the selection that the link asks for, and customer and appointment are mutually exclusive', async () => {
      await abrirNovo();
      preencherBasico('1');
      definir('dataVencimento', '2026-12-20');
      radio('vinculo', 'AGENDAMENTO');
      enviar();
      expect(erros()).toEqual(['Selecione o agendamento.']);
      expect(el().querySelector('#clienteId')).toBeNull();
      radio('vinculo', 'CLIENTE');
      expect(el().querySelector('#agendamentoId')).toBeNull();
      http.expectNone((r) => r.url === LISTA);
    });

    it('drops the link when the type changes to DESPESA', async () => {
      await abrirNovo();
      radio('vinculo', 'CLIENTE');
      definir('clienteId', '7');
      radio('tipo', 'DESPESA');
      preencherBasico('2');
      definir('dataVencimento', '2026-12-20');
      enviar();
      const body = post().request.body;
      expect(body).not.toHaveProperty('clienteId');
      expect(body).not.toHaveProperty('agendamentoId');
      http.match(() => true);
    });
  });

  describe('Idempotency-Key on creation', () => {
    const prepararPago = async () => {
      await abrirNovo();
      radio('status', 'PAGO');
      preencherBasico('1');
      definir('formaPagamento', 'PIX');
    };

    it('retries the exact same operation with the same key after an uncertain failure', async () => {
      await prepararPago();
      enviar();
      const primeira = post();
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.error(new ProgressEvent('error'));
      harness.detectChanges();
      expect(el().querySelector('.alert')!.textContent).toContain('conectar ao servidor');

      enviar();
      const segunda = post();
      expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
      expect(segunda.request.body).toEqual(primeira.request.body);
      segunda.flush(lancamento({ id: 9, status: 'PAGO' }));
    });

    it('generates a new key when the data changed (a different logical operation)', async () => {
      await prepararPago();
      enviar();
      const primeira = post();
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();

      definir('valor', '150');
      enviar();
      const segunda = post();
      expect(segunda.request.headers.get('Idempotency-Key')).not.toBe(chave);
      segunda.error(new ProgressEvent('error'));
    });

    it('prevents duplicate submissions while the request is in progress', async () => {
      await prepararPago();
      enviar();
      enviar();
      const req = post(); // expectOne: a second request would fail the test
      expect((el().querySelector('button[type="submit"]') as HTMLButtonElement).disabled).toBe(true);
      req.flush(lancamento({ id: 9 }));
    });
  });

  describe('backend errors on creation', () => {
    it('shows the backend message on 409 and maps field errors on 400, never raw exceptions', async () => {
      await abrirNovo();
      radio('status', 'PAGO');
      preencherBasico('1');
      definir('formaPagamento', 'PIX');
      enviar();
      post().flush(
        { message: 'O valor excede o saldo restante do agendamento (R$ 50.00).' },
        { status: 409, statusText: 'Conflict' },
      );
      harness.detectChanges();
      expect(el().querySelector('.alert')!.textContent).toContain('excede o saldo restante');

      enviar();
      post().flush(
        { message: 'Dados inválidos', errors: [{ field: 'descricao', message: 'Descrição inválida no servidor.' }] },
        { status: 400, statusText: 'Bad Request' },
      );
      harness.detectChanges();
      expect(erros()).toContain('Descrição inválida no servidor.');

      definir('descricao', 'Outra');
      enviar();
      post().flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();
      expect(el().querySelector('.alert')!.textContent).toBe(
        'Não foi possível salvar o lançamento. Tente novamente em instantes.',
      );
    });
  });

  describe('editing', () => {
    it('loads a pending revenue and sends the editable fields only (no type or appointment)', async () => {
      await abrirEdicao(lancamento());
      expect((campo('descricao') as HTMLInputElement).value).toBe('Atendimento');
      expect((campo('valor') as HTMLInputElement).value).toBe('120');
      expect((campo('categoriaId') as HTMLSelectElement).value).toBe('1');
      expect((campo('clienteId') as HTMLSelectElement).value).toBe('7');
      expect(el().querySelector('[data-testid="tipo-fixo"]')!.textContent).toContain('não pode ser alterado');
      expect(el().querySelector('input[type="radio"]')).toBeNull();

      definir('descricao', 'Novo nome');
      definir('clienteId', '');
      enviar();

      const req = http.expectOne(`${LISTA}/5`);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({
        descricao: 'Novo nome',
        valor: 120,
        dataVencimento: '2026-12-20',
        categoriaId: 1,
        observacoes: 'obs',
        clienteId: null,
      });
      req.flush(lancamento({ descricao: 'Novo nome' }));
      await harness.fixture.whenStable();
      expect(router.url).toBe('/financeiro/lancamentos/5');
    });

    it('requires the due date when editing', async () => {
      await abrirEdicao(lancamento());
      definir('dataVencimento', '');
      enviar();
      http.expectNone((r) => r.method === 'PUT');
      expect(erros()).toEqual(['A data de vencimento é obrigatória.']);
    });

    it('does not offer customer editing for entries linked to an appointment or for expenses', async () => {
      await abrirEdicao(lancamento({ agendamentoId: 10, clienteId: null }));
      expect(campo('clienteId')).toBeNull();
      expect(el().querySelector('[data-testid="tipo-fixo"]')!.textContent).toContain('Agendamento nº 10');
      enviar();
      const req = http.expectOne(`${LISTA}/5`);
      expect(req.request.body.clienteId).toBeNull();
      expect(req.request.body).not.toHaveProperty('agendamentoId');
      expect(req.request.body).not.toHaveProperty('tipo');
      req.flush(lancamento());
    });

    it('edits an expense with expense categories only', async () => {
      await abrirEdicao(lancamento({ tipo: 'DESPESA', categoriaId: 2, clienteId: null }));
      expect(opcoes('categoriaId')).toEqual(['Aluguel', 'Energia']);
      expect(campo('clienteId')).toBeNull();
    });

    it.each(['PAGO', 'CANCELADO'] as const)('does not allow editing a %s entry', async (status) => {
      await abrirEdicao(lancamento({ status }));
      expect(el().textContent).toContain('Este lançamento não pode ser editado');
      expect(el().querySelector('form')).toBeNull();
      http.expectNone((r) => r.method === 'PUT');
    });

    it('shows the 409 conflict and 404 messages clearly', async () => {
      await abrirEdicao(lancamento());
      enviar();
      http
        .expectOne(`${LISTA}/5`)
        .flush(
          { message: 'Somente lançamentos pendentes podem ser alterados (status atual: PAGO).' },
          { status: 409, statusText: 'Conflict' },
        );
      harness.detectChanges();
      expect(el().querySelector('.alert')!.textContent).toContain('Somente lançamentos pendentes');
    });

    it('shows an error when the entry cannot be loaded, with retry', async () => {
      harness = await RouterTestingHarness.create();
      await harness.navigateByUrl('/financeiro/lancamentos/5/editar', LancamentoForm);
      http.expectOne((r) => r.url === `${API}/api/categorias-financeiras`).flush(categorias);
      http.expectOne(`${LISTA}/5`).flush(null, { status: 404, statusText: 'Not Found' });
      harness.detectChanges();
      expect(el().querySelector('[role="alert"]')!.textContent).toContain('Lançamento não encontrado');

      Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.includes('Tentar novamente'))!.click();
      http.expectOne(`${LISTA}/5`).flush(lancamento({ status: 'PAGO' }));
      harness.detectChanges();
      expect(el().textContent).toContain('não pode ser editado');
    });
  });
});
