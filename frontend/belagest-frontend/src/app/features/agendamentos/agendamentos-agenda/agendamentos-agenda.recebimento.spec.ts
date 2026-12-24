import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { Agendamento, AgendamentoStatus } from '../agendamento.model';
import { AgendamentosAgenda } from './agendamentos-agenda';

@Component({ template: '' })
class Outra {}

const API = environment.apiUrl;
const AGENDAMENTOS = `${API}/api/agendamentos`;
const LANCAMENTOS = `${API}/api/lancamentos`;
const CATEGORIAS = `${API}/api/categorias-financeiras`;

// 10/12/2026, 12:00 in São Paulo
const AGORA = new Date('2026-12-10T15:00:00Z');

const atendimento = (status: AgendamentoStatus): Agendamento => ({
  id: 1,
  clienteId: 7,
  clienteNome: 'Carla',
  dataHoraInicio: '2026-12-10T10:00:00-03:00',
  dataHoraFim: '2026-12-10T11:00:00-03:00',
  status,
  observacoes: null,
  dataCancelamento: null,
  precoTotal: 200,
  duracaoTotalMinutos: 60,
  foraDoHorarioComercial: false,
  servicos: [
    { servicoId: 10, nome: 'Limpeza de pele', precoAplicado: 120, duracaoAplicada: 30 },
    { servicoId: 11, nome: 'Massagem', precoAplicado: 80, duracaoAplicada: 30 },
  ],
  dataCriacao: '2026-12-01T09:00:00-03:00',
  dataAtualizacao: '2026-12-01T09:00:00-03:00',
});

const categorias = [
  { id: 1, nome: 'Serviços', tipo: 'RECEITA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
];

const recebida = (valorRestanteEstornavel: number) => ({
  receitaId: 30,
  descricao: 'Sinal',
  valorOriginal: valorRestanteEstornavel,
  dataPagamentoOriginal: '2026-12-09',
  formaPagamentoOriginal: 'PIX',
  valorJaEstornado: 0,
  valorRestanteEstornavel,
});

describe('AgendamentosAgenda: payment after completion', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => normalizar(b.textContent) === texto);
  const click = (texto: string) => {
    botao(texto)!.click();
    harness.detectChanges();
  };
  const campo = (id: string) => el().querySelector<HTMLInputElement>(`#${id}`);
  const definir = (id: string, valor: string) => {
    const c = campo(id)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const marcar = (status: 'PAGO' | 'PENDENTE') => {
    el().querySelector<HTMLInputElement>(`input[type="radio"][value="${status}"]`)!.click();
    harness.detectChanges();
  };
  const saldo = (nome: string) =>
    normalizar(el().querySelector(`[data-saldo="${nome}"]`)?.textContent);
  const erros = () => normalizar(el().querySelector('form')!.textContent);
  const badge = () => normalizar(el().querySelector('.appt .badge')!.textContent);

  const responderSaldo = (receitas: unknown[] = []) => {
    http.expectOne(`${AGENDAMENTOS}/1/receitas-estornaveis`).flush(receitas);
    harness.detectChanges();
  };
  const abrirAgenda = async (lista: Agendamento[]) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/agendamentos');
    http.expectOne((r) => r.url === AGENDAMENTOS).flush(lista);
    harness.detectChanges();
  };
  const valor = (nome: string) =>
    normalizar(el().querySelector(`[data-valor="${nome}"]`)?.textContent);
  const abrirPeloCard = (receitas: unknown[] = []) => {
    click('Registrar recebimento');
    http.expectOne((r) => r.url === CATEGORIAS).flush(categorias);
    responderSaldo(receitas);
  };
  const concluir = async (receitas: unknown[] = []) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/agendamentos');
    http.expectOne((r) => r.url === AGENDAMENTOS).flush([atendimento('CONFIRMADO')]);
    harness.detectChanges();
    click('Concluir');
    http.expectOne(`${AGENDAMENTOS}/1/status`).flush(atendimento('CONCLUIDO'));
    harness.detectChanges();
    responderSaldo(receitas);
  };
  const abrirFormulario = async (receitas: unknown[] = []) => {
    await concluir();
    abrirPeloCard(receitas);
  };
  const salvar = () => click('Salvar');
  const envio = () => http.expectOne((r) => r.url === LANCAMENTOS && r.method === 'POST');
  const concluirEnvio = (status: 'PAGO' | 'PENDENTE', receitas: unknown[] = []) => {
    envio().flush({ id: 50, status });
    responderSaldo(receitas);
    http.expectOne(`${AGENDAMENTOS}/1`).flush(atendimento('CONCLUIDO'));
    harness.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'agendamentos', component: AgendamentosAgenda },
          { path: 'outra', component: Outra },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  it('offers to register the payment after completing', async () => {
    await concluir();

    expect(el().textContent).toContain('Atendimento concluído!');
    expect(el().textContent).toContain('Deseja registrar o pagamento deste atendimento agora?');
    expect(botao('Registrar recebimento')).toBeDefined();
    expect(botao('Agora não')).toBeDefined();
  });

  it('keeps the appointment completed on "Agora não" without any further request', async () => {
    await concluir();
    click('Agora não');

    expect(el().querySelector('.recebimento')).toBeNull();
    expect(badge()).toBe('Concluído');
  });

  it('opens the form prefilled for this appointment', async () => {
    await abrirFormulario();

    expect(campo('valor')!.value).toBe('200');
    expect(campo('descricao')!.value).toBe('Limpeza de pele, Massagem');
    expect(campo('categoriaId')!.value).toBe('1');
    expect(campo('dataPagamento')!.value).toBe('2026-12-10');
    expect(el().querySelector('input[value="DESPESA"]')).toBeNull();
    expect(el().querySelector('input[value="AGENDAMENTO"]')).toBeNull();
    expect(el().textContent).toContain('Carla');
    expect(saldo('total')).toBe('R$ 200,00');
  });

  it('accepts a partial PAGO receipt linked to the appointment', async () => {
    await abrirFormulario();
    definir('valor', '50');
    definir('formaPagamento', 'PIX');

    expect(saldo('atual')).toBe('R$ 50,00');
    expect(saldo('restante')).toBe('R$ 150,00');
    salvar();

    const req = envio();
    expect(req.request.body).toEqual({
      tipo: 'RECEITA',
      status: 'PAGO',
      categoriaId: 1,
      descricao: 'Limpeza de pele, Massagem',
      valor: 50,
      dataPagamento: '2026-12-10',
      formaPagamento: 'PIX',
      agendamentoId: 1,
    });
    expect(req.request.headers.get('Idempotency-Key')).toBeTruthy();
    req.flush({ id: 50, status: 'PAGO' });
    responderSaldo([recebida(50)]);
    http.expectOne(`${AGENDAMENTOS}/1`).flush(atendimento('CONCLUIDO'));
    harness.detectChanges();

    expect(el().textContent).toContain('Recebimento registrado com sucesso.');
    expect(el().querySelector('.recebimento')).toBeNull();
  });

  it('discounts existing payments and blocks amounts above the balance', async () => {
    await abrirFormulario([recebida(50), recebida(30)]);

    expect(saldo('recebido')).toBe('R$ 80,00');
    expect(campo('valor')!.value).toBe('120');
    definir('valor', '120.01');
    definir('formaPagamento', 'PIX');
    salvar();

    expect(erros()).toContain('não pode ultrapassar o saldo restante');
    http.expectNone((r) => r.method === 'POST');
  });

  it('shows that a fully paid appointment has nothing left to receive', async () => {
    await abrirFormulario([recebida(200)]);

    expect(el().textContent).toContain('já está totalmente pago');
    expect(el().querySelector('form')).toBeNull();
  });

  it('requires payment date and method for PAGO', async () => {
    await abrirFormulario();
    definir('dataPagamento', '');
    salvar();

    expect(erros()).toContain('A data do pagamento é obrigatória.');
    expect(erros()).toContain('Selecione a forma de pagamento.');
    http.expectNone((r) => r.method === 'POST');
  });

  it('requires a due date for PENDENTE and sends no payment data or key', async () => {
    await abrirFormulario();
    marcar('PENDENTE');
    salvar();
    expect(erros()).toContain('A data de vencimento é obrigatória.');
    http.expectNone((r) => r.method === 'POST');

    definir('dataVencimento', '2026-12-20');
    salvar();
    const req = envio();
    expect(req.request.body.dataVencimento).toBe('2026-12-20');
    expect(req.request.body).not.toHaveProperty('dataPagamento');
    expect(req.request.body).not.toHaveProperty('formaPagamento');
    expect(req.request.headers.has('Idempotency-Key')).toBe(false);
    req.flush({ id: 50, status: 'PENDENTE' });
    responderSaldo();
    http.expectOne(`${AGENDAMENTOS}/1`).flush(atendimento('CONCLUIDO'));
    harness.detectChanges();

    expect(el().textContent).toContain('Recebimento pendente registrado com sucesso.');
  });

  it('keeps completion and data on failure, and reuses the key on an identical retry', async () => {
    await abrirFormulario();
    definir('valor', '75');
    definir('formaPagamento', 'DINHEIRO');
    salvar();
    const primeira = envio();
    const chave = primeira.request.headers.get('Idempotency-Key');
    primeira.flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();

    expect(el().querySelector('form [role="alert"]')).not.toBeNull();
    expect(campo('valor')!.value).toBe('75');
    expect(campo('formaPagamento')!.value).toBe('DINHEIRO');
    expect(badge()).toBe('Concluído');
    // no status change was requested: http.verify() would fail otherwise

    salvar();
    const segunda = envio();
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
    segunda.flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();

    click('Fechar');
    responderSaldo();
    expect(badge()).toBe('Concluído');
  });

  it('refreshes the balance after a conflict without overwriting what was typed', async () => {
    await abrirFormulario();
    definir('formaPagamento', 'PIX');
    salvar();
    envio().flush(
      { message: 'O valor excede o saldo restante do agendamento.' },
      { status: 409, statusText: 'Conflict' },
    );
    http.expectOne(`${AGENDAMENTOS}/1/receitas-estornaveis`).flush([recebida(150)]);
    harness.detectChanges();

    expect(saldo('recebido')).toBe('R$ 150,00');
    expect(campo('valor')!.value).toBe('200');
    expect(erros()).toContain('excede o saldo restante');
  });

  it('blocks the form until the balance can be loaded', async () => {
    await concluir();
    click('Registrar recebimento');
    http.expectOne((r) => r.url === CATEGORIAS).flush(categorias);
    http
      .expectOne(`${AGENDAMENTOS}/1/receitas-estornaveis`)
      .flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().querySelector('form')).toBeNull();

    click('Tentar novamente');
    http.expectOne(`${AGENDAMENTOS}/1/receitas-estornaveis`).flush([]);
    harness.detectChanges();
    expect(campo('valor')!.value).toBe('200');
    definir('formaPagamento', 'PIX');
    salvar();
    concluirEnvio('PAGO');
  });

  describe('completed cards', () => {
    const concluido = () => atendimento('CONCLUIDO');

    it('shows the balance and the action when nothing was received', async () => {
      await abrirAgenda([concluido()]);
      expect(el().textContent).toContain('Verificando valores recebidos');
      expect(botao('Registrar recebimento')).toBeUndefined();
      responderSaldo();

      expect([valor('total'), valor('recebido'), valor('restante')]).toEqual([
        'R$ 200,00',
        'R$ 0,00',
        'R$ 200,00',
      ]);
      expect(botao('Registrar recebimento')!.getAttribute('aria-label')).toContain('Carla');
    });

    it('shows what is left after a partial payment with refunds', async () => {
      await abrirAgenda([concluido()]);
      responderSaldo([{ ...recebida(50), valorOriginal: 80, valorJaEstornado: 30 }]);

      expect(valor('recebido')).toBe('R$ 50,00');
      expect(valor('restante')).toBe('R$ 150,00');
      expect(botao('Registrar recebimento')).toBeDefined();
    });

    it('marks a fully paid appointment and offers no action', async () => {
      await abrirAgenda([concluido()]);
      responderSaldo([recebida(120), recebida(80)]);

      expect(el().textContent).toContain('Pago integralmente');
      expect(botao('Registrar recebimento')).toBeUndefined();
    });

    it.each(['CANCELADO', 'AGENDADO', 'CONFIRMADO'] as const)(
      'offers nothing for a %s appointment',
      async (status) => {
        await abrirAgenda([atendimento(status)]);

        expect(botao('Registrar recebimento')).toBeUndefined();
        expect(el().querySelector('.financeiro')).toBeNull();
      },
    );

    it('does not offer the action while the balance is unknown', async () => {
      await abrirAgenda([concluido()]);
      http
        .expectOne(`${AGENDAMENTOS}/1/receitas-estornaveis`)
        .flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();
      expect(botao('Registrar recebimento')).toBeUndefined();

      click('Tentar novamente');
      responderSaldo();
      expect(botao('Registrar recebimento')).toBeDefined();
    });

    it('keeps the action after "Agora não"', async () => {
      await concluir();
      click('Agora não');

      expect(el().querySelectorAll('.appt button').length).toBe(1);
      abrirPeloCard();
      expect(campo('valor')!.value).toBe('200');
    });

    it('can be closed and reopened, prefilled and without creating anything', async () => {
      await abrirAgenda([concluido()]);
      responderSaldo();
      abrirPeloCard();
      definir('valor', '10');
      click('Fechar');
      responderSaldo();
      http.expectNone((r) => r.method === 'POST');

      abrirPeloCard();
      expect(campo('valor')!.value).toBe('200');
    });

    it('is still there after leaving the agenda and coming back', async () => {
      await concluir();
      await harness.navigateByUrl('/outra');
      await harness.navigateByUrl('/agendamentos');
      http.expectOne((r) => r.url === AGENDAMENTOS).flush([concluido()]);
      harness.detectChanges();
      responderSaldo([recebida(50)]);

      expect(valor('restante')).toBe('R$ 150,00');
      expect(botao('Registrar recebimento')).toBeDefined();
    });

    it('updates after a partial payment and drops the action once settled', async () => {
      await abrirAgenda([concluido()]);
      responderSaldo();
      abrirPeloCard();
      definir('valor', '50');
      definir('formaPagamento', 'PIX');
      salvar();
      concluirEnvio('PAGO', [recebida(50)]);
      expect(valor('recebido')).toBe('R$ 50,00');
      expect(valor('restante')).toBe('R$ 150,00');

      abrirPeloCard([recebida(50)]);
      expect(campo('valor')!.value).toBe('150');
      definir('formaPagamento', 'PIX');
      salvar();
      concluirEnvio('PAGO', [recebida(50), recebida(150)]);

      expect(el().textContent).toContain('Pago integralmente');
      expect(botao('Registrar recebimento')).toBeUndefined();
    });

    it('reuses the key when the same receipt is retried after reopening', async () => {
      const tentar = () => {
        abrirPeloCard();
        definir('formaPagamento', 'PIX');
        salvar();
        const req = envio();
        req.flush(null, { status: 500, statusText: 'Error' });
        harness.detectChanges();
        click('Fechar');
        responderSaldo();
        return req.request.headers.get('Idempotency-Key');
      };
      await abrirAgenda([concluido()]);
      responderSaldo();

      const primeira = tentar();
      expect(tentar()).toBe(primeira);
    });
  });
});
