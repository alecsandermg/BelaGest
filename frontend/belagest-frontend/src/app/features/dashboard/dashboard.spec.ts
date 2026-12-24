import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../../core/interceptors/auth.interceptor';
import { SessionService } from '../../core/services/session.service';
import { Agendamento, AgendamentoStatus } from '../agendamentos/agendamento.model';
import { Cliente } from '../clientes/cliente.model';
import { Dashboard } from './dashboard';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const CLIENTES_URL = `${API}/api/clientes`;
const AGENDAMENTOS_URL = `${API}/api/agendamentos`;
const RESUMO_URL = `${API}/api/lancamentos/resumo`;

// Thursday 10/12/2026, 12:00 in São Paulo (15:00 UTC).
const AGORA = new Date('2026-12-10T15:00:00Z');

const hora = (h: number, m = 0, dia = '10') =>
  `2026-12-${dia}T${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:00-03:00`;

const agendamento = (
  id: number,
  inicio: string,
  fim: string,
  extra: Partial<Agendamento> = {},
): Agendamento => ({
  id,
  clienteId: id,
  clienteNome: `Cliente ${id}`,
  dataHoraInicio: inicio,
  dataHoraFim: fim,
  status: 'AGENDADO',
  observacoes: null,
  dataCancelamento: null,
  precoTotal: 100,
  duracaoTotalMinutos: 60,
  foraDoHorarioComercial: false,
  servicos: [{ servicoId: 10, nome: 'Limpeza', precoAplicado: 100, duracaoAplicada: 60 }],
  dataCriacao: '2026-12-01T09:00:00-03:00',
  dataAtualizacao: '2026-12-01T09:00:00-03:00',
  ...extra,
});

const comStatus = (id: number, status: AgendamentoStatus, h = 13) =>
  agendamento(id, hora(h), hora(h + 1), { status });

const clientes = (n: number): Cliente[] =>
  Array.from({ length: n }, (_, i) => ({
    id: i + 1,
    nome: `Cliente ${i + 1}`,
    telefone: '11999999999',
    email: null,
    dataNascimento: null,
    observacoes: null,
    dataCriacao: '2026-12-01T09:00:00',
    dataAtualizacao: '2026-12-01T09:00:00',
  }));

const erro = (status: number) => ({ status, statusText: 'Error' });

describe('Dashboard', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const open = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard', Dashboard);
  };
  const reqClientes = () => http.expectOne(CLIENTES_URL);
  const reqAgendamentos = (inicio = '2026-12-10', fim = '2026-12-17') =>
    http.expectOne(
      (r) =>
        r.url === AGENDAMENTOS_URL &&
        r.params.get('inicio') === `${inicio}T00:00:00-03:00` &&
        r.params.get('fim') === `${fim}T00:00:00-03:00`,
    );
  const reqMes = (inicio = '2026-12-01', fim = '2027-01-01') => reqAgendamentos(inicio, fim);
  const reqResumo = (inicio = '2026-12-01', fim = '2026-12-31') =>
    http.expectOne(
      (r) => r.url === RESUMO_URL && r.params.get('inicio') === inicio && r.params.get('fim') === fim,
    );
  const resumo = (receitaBruta: number, estornos = 0) => ({
    receitaBruta,
    estornos,
    receitaLiquida: receitaBruta - estornos,
  });
  const responderMes = (lista: Agendamento[] = [], receitaBruta = 0, estornos = 0) => {
    reqMes().flush(lista);
    reqResumo().flush(resumo(receitaBruta, estornos));
  };
  const responder = (nClientes: number, lista: Agendamento[]) => {
    reqClientes().flush(clientes(nClientes));
    reqAgendamentos().flush(lista);
    responderMes();
    harness.detectChanges();
  };
  const kpi = (label: string) =>
    Array.from(el().querySelectorAll<HTMLElement>('.kpi')).find(
      (c) => c.querySelector('dt')!.textContent!.trim() === label,
    )!;
  const valor = (label: string) => kpi(label).querySelector('dd')!;
  const texto = (label: string) => valor(label).textContent!.replace(/\s+/g, ' ').trim();
  const cartaoAgendamentos = () => el().querySelector('[aria-labelledby="appointments-title"]')!;
  const itens = () => Array.from(cartaoAgendamentos().querySelectorAll<HTMLElement>('.upcoming__item'));
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.trim() === texto)!;
  const clicar = (e: Element) => {
    (e as HTMLElement).click();
    harness.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'dashboard', component: Dashboard },
          { path: 'login', component: Stub },
          { path: 'clientes', component: Stub },
          { path: 'agendamentos', component: Stub },
          { path: 'servicos', component: Stub },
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

  it('shows the welcome heading and subtitle', async () => {
    await open();
    responder(0, []);

    expect(el().querySelector('h2')!.textContent).toBe('Visão geral');
    expect(el().querySelector('.welcome__subtitle')!.textContent).toBe('Acompanhe seu negócio');
  });

  describe('requests', () => {
    it('loads clients and appointments in parallel, requesting today plus six more days in São Paulo time', async () => {
      await open();

      // Both are pending at the same time, before either one answers.
      const clientesReq = reqClientes();
      const agendamentosReq = reqAgendamentos();

      expect(clientesReq.request.method).toBe('GET');
      expect(clientesReq.request.params.keys()).toEqual([]);
      expect(agendamentosReq.request.method).toBe('GET');
      expect(agendamentosReq.request.params.keys().sort()).toEqual(['fim', 'inicio']);
      expect(agendamentosReq.request.params.get('inicio')).toBe('2026-12-10T00:00:00-03:00');
      // Seven calendar days after today at 00:00, exclusive.
      expect(agendamentosReq.request.params.get('fim')).toBe('2026-12-17T00:00:00-03:00');

      clientesReq.flush([]);
      agendamentosReq.flush([]);
      responderMes();
    });

    it('uses the São Paulo date even when it differs from the UTC date', async () => {
      // 22:30 in São Paulo on the 10th is already the 11th in UTC.
      vi.setSystemTime(new Date('2026-12-11T01:30:00Z'));
      await open();

      reqClientes().flush([]);
      reqAgendamentos('2026-12-10', '2026-12-17').flush([]);
      responderMes();
    });

    it('does not send credentials by hand: the interceptor attaches the stored token', async () => {
      TestBed.inject(SessionService).start('token-123', 1800);
      await open();

      expect(reqClientes().request.headers.get('Authorization')).toBe('Bearer token-123');
      expect(reqAgendamentos().request.headers.get('Authorization')).toBe('Bearer token-123');
      expect(reqMes().request.headers.get('Authorization')).toBe('Bearer token-123');
      expect(reqResumo().request.headers.get('Authorization')).toBe('Bearer token-123');
    });
  });

  describe('loading', () => {
    it('shows a loading indicator instead of zero while requests are pending', async () => {
      await open();

      for (const label of ['Clientes', 'Agendamentos hoje']) {
        expect(valor(label).getAttribute('aria-busy')).toBe('true');
        expect(texto(label)).toContain('Carregando');
        expect(texto(label)).not.toMatch(/\d/);
      }
      expect(cartaoAgendamentos().textContent).toContain('Carregando agendamentos');
      expect(cartaoAgendamentos().querySelector('[role="status"]')).not.toBeNull();

      reqClientes().flush([]);
      reqAgendamentos().flush([]);
      responderMes();
    });

    it('resolves each request independently', async () => {
      await open();

      reqClientes().flush(clientes(4));
      harness.detectChanges();

      expect(texto('Clientes')).toBe('4');
      expect(texto('Agendamentos hoje')).toContain('Carregando');
      expect(cartaoAgendamentos().textContent).toContain('Carregando agendamentos');

      reqAgendamentos().flush([]);
      responderMes();
    });
  });

  describe('KPI cards', () => {
    it('shows the four KPI cards, with "Agendamentos hoje" as the second label', async () => {
      await open();
      responder(0, []);

      expect(
        Array.from(el().querySelectorAll('.kpi')).map((c) => c.querySelector('dt')!.textContent!.trim()),
      ).toEqual(['Clientes', 'Agendamentos hoje', 'Atendimentos', 'Faturamento']);
    });

    it('shows the number of registered clients', async () => {
      await open();
      responder(7, []);

      expect(texto('Clientes')).toBe('7');
      expect(valor('Clientes').getAttribute('aria-busy')).toBe('false');
    });

    it('shows zero, not a placeholder, when requests succeed with no records', async () => {
      await open();
      responder(0, []);

      expect(texto('Clientes')).toBe('0');
      expect(texto('Agendamentos hoje')).toBe('0');
      expect(texto('Clientes')).not.toContain('Indisponível');
    });

    it('counts AGENDADO, CONFIRMADO and CONCLUIDO today and excludes CANCELADO', async () => {
      await open();
      responder(1, [
        comStatus(1, 'AGENDADO', 9),
        comStatus(2, 'CONFIRMADO', 10),
        comStatus(3, 'CONCLUIDO', 11),
        comStatus(4, 'CANCELADO', 12),
        comStatus(5, 'CANCELADO', 13),
      ]);

      expect(texto('Agendamentos hoje')).toBe('3');
    });

    it('counts by the São Paulo start date, not the UTC date or the end date', async () => {
      await open();
      responder(1, [
        // 21:30 in São Paulo: the 11th in UTC, still today here.
        agendamento(1, '2026-12-11T00:30:00Z', '2026-12-11T01:30:00Z'),
        // Starts at 23:30 today and ends tomorrow: counts today.
        agendamento(2, hora(23, 30), hora(0, 30, '11')),
        // Starts tomorrow at 00:00: belongs to the next day.
        agendamento(3, hora(0, 0, '11'), hora(1, 0, '11')),
        // Started yesterday and ends today: belongs to the previous day.
        agendamento(4, hora(23, 30, '09'), hora(0, 30)),
      ]);

      expect(texto('Agendamentos hoje')).toBe('2');
    });

    it('counts only CONCLUIDO appointments of the current month', async () => {
      await open();
      reqClientes().flush([]);
      reqAgendamentos().flush([]);
      reqMes().flush([
        comStatus(1, 'CONCLUIDO', 9),
        agendamento(2, hora(10, 0, '02'), hora(11, 0, '02'), { status: 'CONCLUIDO' }),
        comStatus(3, 'AGENDADO', 11),
        comStatus(4, 'CONFIRMADO', 12),
        comStatus(5, 'CANCELADO', 13),
      ]);
      reqResumo().flush(resumo(0));
      harness.detectChanges();

      expect(texto('Atendimentos')).toBe('2');
    });

    it('shows the gross revenue of the month in BRL, not reduced by refunds', async () => {
      await open();
      reqClientes().flush([]);
      reqAgendamentos().flush([]);
      responderMes([], 1234.5, 200);
      harness.detectChanges();

      expect(texto('Faturamento')).toBe('R$ 1.234,50');
    });

    it('asks only for the current São Paulo month, leaving previous months out', async () => {
      // 22:00 on 30/11 in São Paulo is already December in UTC.
      vi.setSystemTime(new Date('2026-12-01T01:00:00Z'));
      await open();

      reqClientes().flush([]);
      reqAgendamentos('2026-11-30', '2026-12-07').flush([]);
      reqMes('2026-11-01', '2026-12-01').flush([]);
      reqResumo('2026-11-01', '2026-11-30').flush(resumo(0));
    });

    it('shows zero, not a placeholder, for a month without movement', async () => {
      await open();
      responder(0, []);

      expect(texto('Atendimentos')).toBe('0');
      expect(texto('Faturamento')).toBe('R$ 0,00');
    });

    it('shows loading, then independent errors with retry, for both month metrics', async () => {
      await open();
      for (const label of ['Atendimentos', 'Faturamento']) {
        expect(texto(label)).toContain('Carregando');
      }
      reqClientes().flush([]);
      reqAgendamentos().flush([]);
      reqMes().flush(null, erro(500));
      reqResumo().flush(null, erro(500));
      harness.detectChanges();

      for (const label of ['Atendimentos', 'Faturamento']) {
        expect(texto(label)).toContain('Indisponível');
        expect(texto(label)).not.toMatch(/\d|R\$/);
      }
      expect(el().querySelectorAll('.kpis__error').length).toBe(2);

      clicar(el().querySelector('[aria-label="Tentar carregar os atendimentos do mês novamente"]')!);
      reqMes().flush([comStatus(1, 'CONCLUIDO')]);
      clicar(el().querySelector('[aria-label="Tentar carregar o faturamento do mês novamente"]')!);
      reqResumo().flush(resumo(80));
      harness.detectChanges();

      expect(texto('Atendimentos')).toBe('1');
      expect(texto('Faturamento')).toBe('R$ 80,00');
      expect(el().querySelector('.kpis__error')).toBeNull();
    });
  });

  describe('upcoming appointments', () => {
    it('shows start time, client, services and status label for each item', async () => {
      await open();
      responder(1, [
        agendamento(1, hora(14), hora(15, 30), {
          clienteNome: 'Maria Souza',
          status: 'CONFIRMADO',
          servicos: [
            { servicoId: 1, nome: 'Limpeza de pele', precoAplicado: 90, duracaoAplicada: 60 },
            { servicoId: 2, nome: 'Massagem', precoAplicado: 60, duracaoAplicada: 30 },
          ],
        }),
      ]);

      const [item] = itens();
      expect(itens().length).toBe(1);
      expect(item.querySelector('.upcoming__time')!.textContent).toBe('14:00');
      expect(item.querySelector('.upcoming__time')!.getAttribute('datetime')).toBe(hora(14));
      expect(item.querySelector('.upcoming__client')!.textContent).toBe('Maria Souza');
      expect(item.querySelector('.upcoming__services')!.textContent).toBe('Limpeza de pele, Massagem');
      expect(item.querySelector('.badge')!.textContent).toBe('Confirmado');
      expect(item.querySelector('.badge')!.classList).toContain('badge--CONFIRMADO');
    });

    it('does not show a date for appointments that start today', async () => {
      await open();
      responder(1, [comStatus(1, 'AGENDADO', 14)]);

      expect(itens()[0].querySelector('.upcoming__date')).toBeNull();
    });

    it('shows the date, with the weekday, for an appointment that does not start today', async () => {
      await open();
      responder(1, [
        comStatus(1, 'AGENDADO', 14),
        agendamento(2, hora(10, 0, '11'), hora(11, 0, '11')),
      ]);

      expect(itens()[0].querySelector('.upcoming__date')).toBeNull();
      expect(itens()[1].querySelector('.upcoming__date')!.textContent).toContain('11/12/2026');
      expect(itens()[1].querySelector('.upcoming__time')!.textContent).toBe('10:00');
    });

    it('lists upcoming appointments from the whole week, in the order received, with dates', async () => {
      await open();
      responder(1, [
        comStatus(1, 'AGENDADO', 14),
        agendamento(2, hora(9, 0, '11'), hora(10, 0, '11'), { status: 'CONFIRMADO' }),
        agendamento(3, hora(15, 0, '13'), hora(16, 0, '13')),
        agendamento(4, hora(8, 0, '16'), hora(9, 0, '16')), // last day of the window
      ]);

      expect(itens().map((i) => i.querySelector('.upcoming__client')!.textContent)).toEqual([
        'Cliente 1',
        'Cliente 2',
        'Cliente 3',
        'Cliente 4',
      ]);
      expect(itens().map((i) => i.querySelector('.upcoming__date')?.textContent ?? null)).toEqual([
        null,
        expect.stringContaining('11/12/2026'),
        expect.stringContaining('13/12/2026'),
        expect.stringContaining('16/12/2026'),
      ]);
    });

    it('limits the week-wide list to five while the KPI counts only today', async () => {
      await open();
      responder(1, [
        comStatus(1, 'AGENDADO', 13),
        comStatus(2, 'CANCELADO', 14),
        comStatus(3, 'CONFIRMADO', 15),
        ...[11, 12, 13, 14, 15].map((d) =>
          agendamento(d * 10, hora(10, 0, String(d)), hora(11, 0, String(d))),
        ),
      ]);

      expect(itens().length).toBe(5);
      expect(itens().map((i) => i.querySelector('.upcoming__client')!.textContent)).toEqual([
        'Cliente 1',
        'Cliente 3',
        'Cliente 110',
        'Cliente 120',
        'Cliente 130',
      ]);
      expect(texto('Agendamentos hoje')).toBe('2');
    });

    it('only lists open appointments that have not ended yet', async () => {
      await open();
      responder(1, [
        agendamento(1, hora(8), hora(9)), // already ended
        agendamento(2, hora(11), hora(12)), // ends exactly now
        comStatus(3, 'CONCLUIDO', 13),
        comStatus(4, 'CANCELADO', 14),
        comStatus(5, 'AGENDADO', 15),
      ]);

      expect(itens().map((i) => i.querySelector('.upcoming__client')!.textContent)).toEqual([
        'Cliente 5',
      ]);
    });

    it('includes an appointment that is already in progress', async () => {
      await open();
      responder(1, [agendamento(1, hora(11, 30), hora(12, 30), { status: 'CONFIRMADO' })]);

      expect(itens().length).toBe(1);
      expect(itens()[0].querySelector('.upcoming__time')!.textContent).toBe('11:30');
    });

    it('keeps the order returned by the API', async () => {
      await open();
      responder(1, [comStatus(3, 'AGENDADO', 16), comStatus(1, 'AGENDADO', 13), comStatus(2, 'AGENDADO', 14)]);

      expect(itens().map((i) => i.querySelector('.upcoming__client')!.textContent)).toEqual([
        'Cliente 3',
        'Cliente 1',
        'Cliente 2',
      ]);
    });

    it('shows at most five appointments while the KPI still counts all of them', async () => {
      await open();
      responder(
        1,
        Array.from({ length: 8 }, (_, i) => agendamento(i + 1, hora(13 + i), hora(14 + i))),
      );

      expect(itens().length).toBe(5);
      expect(itens().map((i) => i.querySelector('.upcoming__client')!.textContent)).toEqual([
        'Cliente 1',
        'Cliente 2',
        'Cliente 3',
        'Cliente 4',
        'Cliente 5',
      ]);
      expect(texto('Agendamentos hoje')).toBe('8');
    });

    it('shows the empty state when there is nothing upcoming', async () => {
      await open();
      responder(1, [comStatus(1, 'CANCELADO', 14), comStatus(2, 'CONCLUIDO', 15)]);
      const section = cartaoAgendamentos();

      expect(section.querySelector('h3')!.textContent).toBe('Próximos agendamentos');
      expect(section.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
      expect(section.querySelector('.empty__title')!.textContent).toBe('Nenhum agendamento por aqui');
      expect(section.querySelectorAll('li, tr').length).toBe(0);
      expect(texto('Agendamentos hoje')).toBe('1');
    });

    it('renders names as text, never as markup', async () => {
      await open();
      responder(1, [
        agendamento(1, hora(14), hora(15), { clienteNome: '<img src=x onerror=alert(1)>' }),
      ]);

      expect(el().querySelector('img')).toBeNull();
      expect(itens()[0].querySelector('.upcoming__client')!.textContent).toBe(
        '<img src=x onerror=alert(1)>',
      );
    });
  });

  describe('failures are independent', () => {
    it('still shows appointments when loading clients fails', async () => {
      await open();
      reqClientes().flush(null, erro(500));
      responderMes();
      reqAgendamentos().flush([comStatus(1, 'AGENDADO', 14), comStatus(2, 'CONFIRMADO', 15)]);
      harness.detectChanges();

      expect(texto('Clientes')).toContain('Indisponível');
      expect(texto('Clientes')).not.toMatch(/\d/);
      expect(el().querySelector('.kpis__error')!.getAttribute('role')).toBe('alert');
      expect(el().querySelector('.kpis__error')!.textContent).toContain('Não foi possível carregar');
      expect(texto('Agendamentos hoje')).toBe('2');
      expect(itens().length).toBe(2);
      expect(cartaoAgendamentos().querySelector('[role="alert"]')).toBeNull();
    });

    it('still shows the client count when loading appointments fails', async () => {
      await open();
      reqClientes().flush(clientes(6));
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();

      expect(texto('Clientes')).toBe('6');
      expect(el().querySelector('.kpis__error')).toBeNull();
      expect(texto('Agendamentos hoje')).toContain('Indisponível');
      const alerta = cartaoAgendamentos().querySelector('[role="alert"]')!;
      expect(alerta.textContent).toContain('Não foi possível carregar os dados');
      expect(itens().length).toBe(0);
      expect(cartaoAgendamentos().textContent).not.toContain('Nenhum agendamento por aqui');
    });

    it('explains a lost connection', async () => {
      await open();
      reqClientes().error(new ProgressEvent('error'));
      reqAgendamentos().error(new ProgressEvent('error'));
      responderMes();
      harness.detectChanges();

      expect(cartaoAgendamentos().textContent).toContain('Não foi possível conectar ao servidor');
      expect(el().querySelector('.kpis__error')!.textContent).toContain(
        'Não foi possível conectar ao servidor',
      );
    });

    it('shows both errors and keeps the KPIs unavailable when everything fails', async () => {
      await open();
      reqClientes().flush(null, erro(500));
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();

      expect(texto('Clientes')).toContain('Indisponível');
      expect(texto('Agendamentos hoje')).toContain('Indisponível');
      expect(el().querySelectorAll('[role="alert"]').length).toBe(2);
    });
  });

  describe('retry', () => {
    it('retries only the clients request and recovers the KPI', async () => {
      await open();
      reqClientes().flush(null, erro(500));
      reqAgendamentos().flush([comStatus(1, 'AGENDADO', 14)]);
      responderMes();
      harness.detectChanges();

      clicar(botao('Tentar novamente'));
      expect(texto('Clientes')).toContain('Carregando');
      expect(el().querySelector('.kpis__error')).toBeNull();
      // Nothing was requested for appointments: http.verify() would fail otherwise.
      reqClientes().flush(clientes(5));
      harness.detectChanges();

      expect(texto('Clientes')).toBe('5');
      expect(el().querySelector('.kpis__error')).toBeNull();
      expect(itens().length).toBe(1);
    });

    it('retries only the appointments request and recovers the list and KPI', async () => {
      await open();
      reqClientes().flush(clientes(2));
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();

      clicar(botao('Tentar novamente'));
      expect(cartaoAgendamentos().textContent).toContain('Carregando agendamentos');
      reqAgendamentos().flush([comStatus(1, 'CONFIRMADO', 14)]);
      harness.detectChanges();

      expect(texto('Agendamentos hoje')).toBe('1');
      expect(itens().length).toBe(1);
      expect(cartaoAgendamentos().querySelector('[role="alert"]')).toBeNull();
      expect(texto('Clientes')).toBe('2');
    });

    it('can fail again and be retried again', async () => {
      await open();
      reqClientes().flush([]);
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();

      clicar(botao('Tentar novamente'));
      reqAgendamentos().flush(null, erro(503));
      harness.detectChanges();

      expect(cartaoAgendamentos().querySelector('[role="alert"]')).not.toBeNull();
      clicar(botao('Tentar novamente'));
      reqAgendamentos().flush([]);
      harness.detectChanges();

      expect(texto('Agendamentos hoje')).toBe('0');
    });

    it('recomputes today and the current time when retrying', async () => {
      await open();
      reqClientes().flush([]);
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();

      // The page stayed open past midnight in São Paulo.
      vi.setSystemTime(new Date('2026-12-11T15:00:00Z'));
      clicar(botao('Tentar novamente'));
      reqAgendamentos('2026-12-11', '2026-12-18').flush([
        agendamento(1, hora(10, 0, '10'), hora(11, 0, '10')), // yesterday: ended
        agendamento(2, hora(14, 0, '11'), hora(15, 0, '11')),
      ]);
      harness.detectChanges();

      expect(texto('Agendamentos hoje')).toBe('1');
      expect(itens().length).toBe(1);
      expect(itens()[0].querySelector('.upcoming__client')!.textContent).toBe('Cliente 2');
    });
  });

  describe('expired session (401)', () => {
    it('clears the session through the interceptor and redirects to login with the dashboard URL', async () => {
      const session = TestBed.inject(SessionService);
      session.start('token-123', 1800);
      await open();

      reqClientes().flush(null, { status: 401, statusText: 'Unauthorized' });
      reqAgendamentos().flush([]);
      responderMes();
      await harness.fixture.whenStable();

      expect(session.getToken()).toBeNull();
      expect(router.url).toBe('/login?returnUrl=%2Fdashboard');
    });

    it('redirects when the appointments request returns 401', async () => {
      await open();

      reqClientes().flush([]);
      reqAgendamentos().flush(null, { status: 401, statusText: 'Unauthorized' });
      responderMes();
      await harness.fixture.whenStable();

      expect(router.url).toBe('/login?returnUrl=%2Fdashboard');
    });

    it('navigates once when both requests return 401', async () => {
      await open();
      const navigate = vi.spyOn(router, 'navigate');

      reqClientes().flush(null, { status: 401, statusText: 'Unauthorized' });
      reqAgendamentos().flush(null, { status: 401, statusText: 'Unauthorized' });
      responderMes();
      await harness.fixture.whenStable();

      expect(navigate).toHaveBeenCalledTimes(1);
      expect(router.url).toBe('/login?returnUrl=%2Fdashboard');
    });

    it('does not redirect for other HTTP errors', async () => {
      await open();
      reqClientes().flush(null, erro(403));
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      await harness.fixture.whenStable();

      expect(router.url).toBe('/dashboard');
    });
  });

  describe('destroy', () => {
    it('cancels pending requests when the component is destroyed', async () => {
      await open();
      const clientesReq = reqClientes();
      const agendamentosReq = reqAgendamentos();
      const mesReq = reqMes();
      const resumoReq = reqResumo();

      harness.fixture.destroy();

      expect(clientesReq.cancelled).toBe(true);
      expect(agendamentosReq.cancelled).toBe(true);
      expect(mesReq.cancelled).toBe(true);
      expect(resumoReq.cancelled).toBe(true);
    });

    it('cancels the previous request when a retry replaces it', async () => {
      await open();
      reqClientes().flush([]);
      reqAgendamentos().flush(null, erro(500));
      responderMes();
      harness.detectChanges();
      clicar(botao('Tentar novamente'));
      const reenvio = reqAgendamentos();

      harness.fixture.destroy();

      expect(reenvio.cancelled).toBe(true);
    });
  });

  describe('quick actions', () => {
    const acoes = [
      ['Nova cliente', '/clientes'],
      ['Agendar horário', '/agendamentos'],
      ['Novo atendimento', '/agendamentos'],
      ['Novo serviço', '/servicos'],
    ];

    it('exposes the quick actions as labelled links to their routes', async () => {
      await open();
      responder(0, []);
      const nav = el().querySelector('nav')!;
      const links = Array.from(nav.querySelectorAll('a'));

      expect(nav.getAttribute('aria-label')).toBe('Ações rápidas');
      expect(links.map((a) => [a.textContent!.trim(), a.getAttribute('href')])).toEqual(acoes);
    });

    it.each(acoes)('navigates to the route for "%s"', async (label, url) => {
      await open();
      responder(0, []);
      const link = Array.from(el().querySelectorAll('a')).find((a) => a.textContent!.trim() === label)!;

      link.click();
      await harness.fixture.whenStable();

      expect(router.url).toBe(url);
    });
  });
});
