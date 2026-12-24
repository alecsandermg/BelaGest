import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { Agendamento, AgendamentoStatus } from '../agendamento.model';
import { AgendamentosAgenda } from './agendamentos-agenda';

@Component({ template: '' })
class Stub {}

const URL = `${environment.apiUrl}/api/agendamentos`;

// Thursday 10/12/2026, 12:00 in São Paulo; the week runs Monday 07/12 to Sunday 13/12.
const AGORA = new Date('2026-12-10T15:00:00Z');

const agendamento = (
  id: number,
  inicio: string,
  extra: Partial<Agendamento> = {},
): Agendamento => ({
  id,
  clienteId: 1,
  clienteNome: `Cliente ${id}`,
  dataHoraInicio: inicio,
  dataHoraFim: inicio.replace('T10:', 'T11:'),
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

const comStatus = (id: number, status: AgendamentoStatus, extra: Partial<Agendamento> = {}) =>
  agendamento(id, '2026-12-10T10:00:00-03:00', { status, ...extra });

describe('AgendamentosAgenda', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  let router: Router;

  const el = () => harness.routeNativeElement!;
  const open = async (url = '/agendamentos') => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
  };
  const semana = (inicio: string, fim: string) =>
    http.expectOne(
      (r) =>
        r.url === URL &&
        r.params.get('inicio') === `${inicio}T00:00:00-03:00` &&
        r.params.get('fim') === `${fim}T00:00:00-03:00`,
    );
  const respond = (inicio: string, fim: string, body: Agendamento[]) => {
    semana(inicio, fim).flush(body);
    harness.detectChanges();
  };
  const semanaAtual = (body: Agendamento[]) => respond('2026-12-07', '2026-12-14', body);
  // Every completed card on screen asks the API for what was already received
  const semRecebimentos = () => {
    http.expectOne(`${URL}/1/receitas-estornaveis`).flush([]);
    harness.detectChanges();
  };
  const click = (el: Element | null) => {
    (el as HTMLElement).click();
    harness.detectChanges();
  };
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button, a')).find((b) => b.textContent?.trim() === texto) ??
    null;
  const dias = () => Array.from(el().querySelectorAll<HTMLElement>('.week__day'));
  const cards = () => Array.from(el().querySelectorAll<HTMLElement>('.appt'));

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(AGORA);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'agendamentos', component: AgendamentosAgenda },
          { path: 'agendamentos/novo', component: Stub },
          { path: 'agendamentos/:id/editar', component: Stub },
          { path: 'login', component: Stub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  it('loads the current Monday-to-Monday week in São Paulo time and shows a loading state', async () => {
    await open();

    expect(el().textContent).toContain('Carregando agendamentos');
    semanaAtual([]);
    expect(el().textContent).toContain('2026');
    expect(dias().length).toBe(7);
    expect(el().querySelector('.week__day--selected')?.getAttribute('aria-label')).toContain(
      'quinta-feira',
    );
    expect(el().querySelector('.week__day--today')).not.toBeNull();
  });

  it('shows the empty state for a day without appointments', async () => {
    await open();
    semanaAtual([]);

    expect(el().textContent).toContain('Nenhum agendamento neste dia');
    expect(cards().length).toBe(0);
  });

  it('shows an error and retries loading', async () => {
    await open();
    semana('2026-12-07', '2026-12-14').flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'Não foi possível carregar',
    );

    click(el().querySelector('.state--error button'));
    semanaAtual([comStatus(1, 'AGENDADO')]);
    expect(cards().length).toBe(1);
  });

  it('groups appointments by São Paulo day, orders them and counts per day', async () => {
    await open();
    semanaAtual([
      agendamento(2, '2026-12-10T23:30:00-03:00', { dataHoraFim: '2026-12-11T00:30:00-03:00' }),
      agendamento(1, '2026-12-10T09:00:00-03:00', { dataHoraFim: '2026-12-10T10:00:00-03:00' }),
      agendamento(3, '2026-12-11T10:00:00-03:00'),
    ]);

    const contagens = dias().map((d) => d.querySelector('.week__count')?.textContent?.trim() ?? '');
    expect(contagens).toEqual(['', '', '', '2', '1', '', '']);
    // 23:30 local is 02:30 UTC on the next day, yet it stays on Thursday
    expect(cards().map((c) => c.querySelector('.appt__client')?.textContent?.trim())).toEqual([
      'Cliente 1',
      'Cliente 2',
    ]);
    expect(cards()[1].textContent).toContain('23:30 – 00:30');
    expect(cards()[1].textContent).toContain('termina em 11/12/2026 00:30');
  });

  it('selects another day to show its agenda', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO'), agendamento(3, '2026-12-11T10:00:00-03:00')]);

    click(dias()[4]);

    expect(dias()[4].getAttribute('aria-pressed')).toBe('true');
    expect(dias()[3].getAttribute('aria-pressed')).toBe('false');
    expect(cards().length).toBe(1);
    expect(cards()[0].textContent).toContain('Cliente 3');
    expect(el().querySelector('#dia-titulo')?.textContent).toContain('11 de dezembro');
  });

  it('navigates between weeks, keeping the weekday, and returns to today', async () => {
    await open();
    semanaAtual([]);

    click(botao('Próxima semana →'));
    respond('2026-12-14', '2026-12-21', [agendamento(9, '2026-12-17T10:00:00-03:00')]);
    expect(el().querySelector('.week__day--selected')?.textContent).toContain('17');
    expect(cards().length).toBe(1);

    click(botao('← Semana anterior'));
    respond('2026-12-07', '2026-12-14', []);
    click(botao('← Semana anterior'));
    respond('2026-11-30', '2026-12-07', []);
    expect(el().querySelector('.week__day--selected')?.textContent).toContain('3');
    expect(el().querySelector('.week__day--today')).toBeNull();

    click(botao('Hoje'));
    respond('2026-12-07', '2026-12-14', []);
    expect(el().querySelector('.week__day--selected')?.getAttribute('aria-label')).toContain(
      '10 de dezembro',
    );
  });

  it('opens the week of the date given in the query string', async () => {
    await open('/agendamentos?data=2026-12-25');

    respond('2026-12-21', '2026-12-28', [agendamento(4, '2026-12-25T10:00:00-03:00')]);
    expect(el().querySelector('#dia-titulo')?.textContent).toContain('25 de dezembro');
    expect(cards().length).toBe(1);
  });

  it('offers new appointments for the selected day', async () => {
    await open();
    semanaAtual([]);
    click(dias()[1]);

    const links = Array.from(
      el().querySelectorAll<HTMLAnchorElement>('a[href^="/agendamentos/novo"]'),
    );
    expect(links.length).toBe(2);
    expect(
      links.every((a) => a.getAttribute('href') === '/agendamentos/novo?data=2026-12-08'),
    ).toBe(true);
  });

  it('allows editing, confirming and cancelling only AGENDADO appointments', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    expect(botao('Confirmar')).not.toBeNull();
    expect(botao('Concluir')).toBeNull();
    expect(botao('Editar')?.getAttribute('href')).toBe('/agendamentos/1/editar');
    expect(botao('Cancelar')).not.toBeNull();
  });

  it('allows editing, completing and cancelling CONFIRMADO appointments', async () => {
    await open();
    semanaAtual([comStatus(1, 'CONFIRMADO')]);

    expect(botao('Confirmar')).toBeNull();
    expect(botao('Concluir')).not.toBeNull();
    expect(botao('Editar')).not.toBeNull();
    expect(botao('Cancelar')).not.toBeNull();
  });

  it.each(['CONCLUIDO', 'CANCELADO'] as const)(
    'shows %s appointments as read-only history',
    async (status) => {
      await open();
      semanaAtual([
        comStatus(1, status, {
          dataCancelamento: status === 'CANCELADO' ? '2026-12-09T18:45:00-03:00' : null,
        }),
      ]);
      if (status === 'CONCLUIDO') semRecebimentos();

      expect(botao('Confirmar')).toBeNull();
      expect(botao('Concluir')).toBeNull();
      expect(botao('Editar')).toBeNull();
      expect(botao('Cancelar')).toBeNull();
      expect(el().querySelector('a[href$="/editar"]')).toBeNull();
      expect(cards()[0].textContent).toContain('Registro histórico');
      if (status === 'CANCELADO') {
        expect(cards()[0].textContent).toContain('Cancelado em 09/12/2026 18:45');
      }
    },
  );

  it('confirms an appointment and updates the card', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    click(botao('Confirmar'));
    const req = http.expectOne(`${URL}/1/status`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ status: 'CONFIRMADO' });
    req.flush(comStatus(1, 'CONFIRMADO'));
    harness.detectChanges();

    expect(el().querySelector('[role="status"]')?.textContent).toContain('Agendamento confirmado.');
    expect(cards()[0].querySelector('.badge')?.textContent).toContain('Confirmado');
    expect(botao('Concluir')).not.toBeNull();
  });

  it('completes a confirmed appointment and turns it into history', async () => {
    await open();
    semanaAtual([comStatus(1, 'CONFIRMADO')]);

    click(botao('Concluir'));
    const req = http.expectOne(`${URL}/1/status`);
    expect(req.request.body).toEqual({ status: 'CONCLUIDO' });
    req.flush(comStatus(1, 'CONCLUIDO'));
    semRecebimentos();

    expect(cards()[0].textContent).toContain('Registro histórico');
    expect(botao('Editar')).toBeNull();
  });

  const abrirCancelamento = (id: number, receitas: unknown[] = []) => {
    click(botao('Cancelar'));
    http.expectOne(`${URL}/${id}/receitas-estornaveis`).flush(receitas);
    harness.detectChanges();
  };

  it('cancels through the dedicated atomic endpoint with a reason and an Idempotency-Key', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    abrirCancelamento(1);
    const campo = el().querySelector<HTMLTextAreaElement>('#motivo-1')!;
    campo.value = '  Cliente desistiu  ';
    campo.dispatchEvent(new Event('input'));
    click(botao('Confirmar cancelamento'));

    http.expectNone(`${URL}/1/status`); // the legacy status endpoint is not used for cancelling
    const req = http.expectOne(`${URL}/1/cancelamento`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ motivo: 'Cliente desistiu' });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    req.flush({
      agendamento: comStatus(1, 'CANCELADO', { dataCancelamento: '2026-12-10T12:00:00-03:00' }),
      estornos: [],
      receitasPendentesCanceladas: [5],
    });
    harness.detectChanges();

    const aviso = el().querySelector('[role="status"]')?.textContent ?? '';
    expect(aviso).toContain('Agendamento cancelado.');
    expect(aviso).toContain('1 receita pendente cancelada.');
    expect(cards()[0].textContent).toContain('Cancelado em 10/12/2026 12:00');
    expect(botao('Editar')).toBeNull();
  });

  it('cancels without a reason, sending no motivo', async () => {
    await open();
    semanaAtual([comStatus(1, 'CONFIRMADO')]);

    abrirCancelamento(1);
    expect(el().textContent).toContain('Motivo do cancelamento (opcional)');
    click(botao('Confirmar cancelamento'));

    const req = http.expectOne(`${URL}/1/cancelamento`);
    expect(req.request.body).toEqual({});
    req.flush({ agendamento: comStatus(1, 'CANCELADO'), estornos: [], receitasPendentesCanceladas: [] });
  });

  it('does not send anything when the cancellation is dismissed', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    abrirCancelamento(1);
    click(botao('Voltar'));

    http.expectNone(`${URL}/1/cancelamento`);
    http.expectNone(`${URL}/1/status`);
    expect(el().querySelector('#motivo-1')).toBeNull();
    expect(botao('Cancelar')).not.toBeNull();
  });

  it.each([409, 404])('explains a %s on a status action and reloads the week', async (status) => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    click(botao('Confirmar'));
    http
      .expectOne(`${URL}/1/status`)
      .flush(
        { message: 'Não é possível alterar o agendamento de CONCLUIDO para CONFIRMADO.' },
        { status, statusText: 'Error' },
      );
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Não é possível alterar');
    // the agenda is reloaded to match the server
    respond('2026-12-07', '2026-12-14', [comStatus(1, 'CONCLUIDO')]);
    semRecebimentos();
    expect(cards()[0].querySelector('.badge')?.textContent).toContain('Concluído');
  });

  it('shows a generic message on a server failure and keeps the appointment', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    click(botao('Confirmar'));
    http.expectOne(`${URL}/1/status`).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'Não foi possível alterar o status',
    );
    expect(cards().length).toBe(1);
    expect(botao('Confirmar')).not.toBeNull();
  });

  it('redirects to the login page when the session expired (401)', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    click(botao('Confirmar'));
    http.expectOne(`${URL}/1/status`).flush(null, { status: 401, statusText: 'Unauthorized' });
    await harness.fixture.whenStable();

    expect(router.url).toContain('/login');
    expect(router.url).toContain('returnUrl');
  });

  it('shows the outside-business-hours warning as a note, not an error', async () => {
    await open();
    semanaAtual([
      comStatus(1, 'AGENDADO', { foraDoHorarioComercial: true }),
      agendamento(2, '2026-12-10T10:00:00-03:00', { foraDoHorarioComercial: false }),
    ]);

    const avisos = el().querySelectorAll('.warning');
    expect(avisos.length).toBe(1);
    expect(avisos[0].getAttribute('role')).toBe('note');
    expect(avisos[0].textContent).toContain('fora do horário comercial');
    expect(cards()[0].contains(avisos[0])).toBe(true);
    expect(el().querySelector('[role="alert"]')).toBeNull();
  });

  it('keeps the whole week in a day strip with the selected day agenda below (small screens)', async () => {
    await open();
    semanaAtual([comStatus(1, 'AGENDADO')]);

    // Every day is a touch-sized button; the wide chips are decorative and hidden from assistive tech.
    expect(dias().every((d) => d.tagName === 'BUTTON')).toBe(true);
    expect(el().querySelector('.week__chips')?.getAttribute('aria-hidden')).toBe('true');
    const semana = el().querySelector('.week')!;
    const agenda = el().querySelector('section.day')!;
    expect(semana.compareDocumentPosition(agenda) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(el().querySelector('section.day .appt')).not.toBeNull();
  });
});
