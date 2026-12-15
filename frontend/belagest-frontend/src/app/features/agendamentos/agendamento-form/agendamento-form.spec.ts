import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { Agendamento } from '../agendamento.model';
import { AgendamentoForm } from './agendamento-form';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const AGENDAMENTOS = `${API}/api/agendamentos`;
const CLIENTES = `${API}/api/clientes`;
const SERVICOS = `${API}/api/servicos`;

const cliente = (id: number, nome: string) => ({
  id,
  nome,
  telefone: '1',
  email: null,
  dataNascimento: null,
  observacoes: null,
  dataCriacao: '',
  dataAtualizacao: '',
});
const servico = (
  id: number,
  nome: string,
  preco: number,
  duracaoMinutos: number,
  ativo = true,
) => ({
  id,
  nome,
  descricao: null,
  preco,
  duracaoMinutos,
  ativo,
  dataCriacao: '',
  dataAtualizacao: '',
});

const CLIENTES_LISTA = [cliente(1, 'Carla'), cliente(2, 'Ana')];
const SERVICOS_LISTA = [
  servico(10, 'Limpeza', 100, 60),
  servico(11, 'Massagem', 50.5, 30),
  servico(12, 'Antigo', 10, 15, false),
];

const existente = (extra: Partial<Agendamento> = {}): Agendamento => ({
  id: 5,
  clienteId: 1,
  clienteNome: 'Carla',
  dataHoraInicio: '2026-12-20T10:00:00-03:00',
  dataHoraFim: '2026-12-20T11:15:00-03:00',
  status: 'AGENDADO',
  observacoes: 'obs',
  dataCancelamento: null,
  precoTotal: 110,
  duracaoTotalMinutos: 75,
  foraDoHorarioComercial: false,
  servicos: [
    { servicoId: 10, nome: 'Limpeza', precoAplicado: 100, duracaoAplicada: 60 },
    { servicoId: 12, nome: 'Antigo', precoAplicado: 10, duracaoAplicada: 15 },
  ],
  dataCriacao: '',
  dataAtualizacao: '',
  ...extra,
});

describe('AgendamentoForm', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement!;
  const open = async (url: string) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
  };
  const carregar = (clientes: unknown[] = CLIENTES_LISTA, servicos: unknown[] = SERVICOS_LISTA) => {
    http.expectOne(CLIENTES).flush(clientes);
    http.expectOne(SERVICOS).flush(servicos);
  };
  const carregarEdicao = (agendamento: Agendamento = existente()) => {
    carregar();
    http.expectOne(`${AGENDAMENTOS}/5`).flush(agendamento);
    harness.detectChanges();
  };
  const type = (id: string, value: string) => {
    const input = el().querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    harness.detectChanges();
  };
  const escolherCliente = (indice: number) => {
    const select = el().querySelector<HTMLSelectElement>('#clienteId')!;
    select.selectedIndex = indice;
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();
  };
  const checkboxes = () =>
    Array.from(el().querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
  const marcar = (indice: number) => {
    checkboxes()[indice].click();
    harness.detectChanges();
  };
  const submit = () => {
    el().querySelector('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  };
  const resumo = () => el().querySelector('.summary')?.textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'agendamentos/novo', component: AgendamentoForm },
          { path: 'agendamentos/:id/editar', component: AgendamentoForm },
          { path: 'agendamentos', component: Stub },
          { path: 'login', component: Stub },
          { path: 'clientes/novo', component: Stub },
          { path: 'servicos/novo', component: Stub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => http.verify());

  describe('creation', () => {
    it('loads existing clients and only active services', async () => {
      await open('/agendamentos/novo');
      expect(el().textContent).toContain('Carregando');
      carregar();
      harness.detectChanges();

      const opcoes = Array.from(el().querySelectorAll('#clienteId option')).map((o) =>
        o.textContent?.trim(),
      );
      expect(opcoes).toEqual(['Selecione uma cliente', 'Ana', 'Carla']);
      expect(checkboxes().length).toBe(2);
      expect(el().textContent).toContain('Limpeza');
      expect(el().textContent).not.toContain('Antigo');
    });

    it('creates an appointment with multiple services and São Paulo offset', async () => {
      await open('/agendamentos/novo');
      carregar();
      harness.detectChanges();

      escolherCliente(2); // Carla
      type('data', '2026-12-20');
      type('hora', '10:00');
      marcar(0);
      marcar(1);
      type('observacoes', '  Primeira visita  ');
      submit();

      const req = http.expectOne(AGENDAMENTOS);
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        clienteId: 1,
        dataHoraInicio: '2026-12-20T10:00:00-03:00',
        servicoIds: [10, 11],
        observacoes: 'Primeira visita',
      });
      req.flush(existente());
      await harness.fixture.whenStable();

      expect(router.url).toBe('/agendamentos?data=2026-12-20');
    });

    it('calculates total price, duration and expected end from the selected services', async () => {
      await open('/agendamentos/novo');
      carregar();
      harness.detectChanges();
      expect(resumo()).toContain('0 min');

      type('data', '2026-12-20');
      type('hora', '10:00');
      marcar(0);
      expect(resumo()).toContain('R$');
      expect(resumo()).toContain('100,00');
      expect(resumo()).toContain('60 min');
      expect(resumo()).toContain('11:00');

      marcar(1);
      expect(resumo()).toContain('150,50');
      expect(resumo()).toContain('90 min');
      expect(resumo()).toContain('11:30');

      marcar(0); // deselect the first one again
      expect(resumo()).toContain('50,50');
      expect(resumo()).toContain('30 min');
      expect(resumo()).toContain('confirmados pelo servidor');
    });

    it('shows Portuguese validation messages and does not call the API', async () => {
      await open('/agendamentos/novo');
      carregar();
      harness.detectChanges();

      submit();

      const texto = el().textContent;
      expect(texto).toContain('Selecione a cliente.');
      expect(texto).toContain('Informe a data do agendamento.');
      expect(texto).toContain('Informe o horário de início.');
      expect(texto).toContain('Selecione ao menos um serviço.');
      http.expectNone(AGENDAMENTOS);
    });

    it('prefills the date from the query string', async () => {
      await open('/agendamentos/novo?data=2026-12-24');
      carregar();
      harness.detectChanges();

      expect(el().querySelector<HTMLInputElement>('#data')!.value).toBe('2026-12-24');
    });

    it.each([
      ['06:00', 0, true],
      ['21:30', 0, true],
      ['10:00', 0, false],
      ['21:00', 0, false],
    ])(
      'warns (without blocking) about %s outside business hours: %s',
      async (hora, indiceServico, aviso) => {
        await open('/agendamentos/novo');
        carregar();
        harness.detectChanges();
        escolherCliente(1);
        type('data', '2026-12-20');
        type('hora', hora);
        marcar(indiceServico); // Limpeza, 60 min

        const nota = el().querySelector('.warning');
        expect(nota !== null).toBe(aviso);
        if (aviso) {
          expect(nota!.getAttribute('role')).toBe('note');
          expect(nota!.textContent).toContain('fora do horário comercial');
          expect(el().querySelector('[role="alert"]')).toBeNull();
        }

        submit();
        const req = http.expectOne(AGENDAMENTOS);
        expect(req.request.body.dataHoraInicio).toBe(`2026-12-20T${hora}:00-03:00`);
        req.flush(existente());
      },
    );

    it('shows the empty states when there are no clients or no active services', async () => {
      await open('/agendamentos/novo');
      carregar([], SERVICOS_LISTA);
      harness.detectChanges();
      expect(el().textContent).toContain('Nenhuma cliente cadastrada');
      expect(el().querySelector('form')).toBeNull();
      expect(el().querySelector('a[href="/clientes/novo"]')).not.toBeNull();
    });

    it('shows the empty state when every service is inactive', async () => {
      await open('/agendamentos/novo');
      carregar(CLIENTES_LISTA, [servico(12, 'Antigo', 10, 15, false)]);
      harness.detectChanges();
      expect(el().textContent).toContain('Nenhum serviço ativo');
      expect(el().querySelector('a[href="/servicos/novo"]')).not.toBeNull();
    });

    it('shows a load error and retries', async () => {
      await open('/agendamentos/novo');
      http.expectOne(SERVICOS).flush([]);
      http.expectOne(CLIENTES).flush(null, { status: 500, statusText: 'Error' });
      harness.detectChanges();
      expect(el().querySelector('[role="alert"]')?.textContent).toContain(
        'Não foi possível carregar',
      );

      el().querySelector<HTMLButtonElement>('.state--error button')!.click();
      carregar();
      harness.detectChanges();
      expect(el().querySelector('form')).not.toBeNull();
    });

    async function preencherEEnviar() {
      await open('/agendamentos/novo');
      carregar();
      harness.detectChanges();
      escolherCliente(1);
      type('data', '2026-12-20');
      type('hora', '10:00');
      marcar(0);
      submit();
    }

    it('shows the backend message on a 409 conflict and stays on the form', async () => {
      await preencherEEnviar();
      http
        .expectOne(AGENDAMENTOS)
        .flush(
          { message: 'O horário informado conflita com outro agendamento.' },
          { status: 409, statusText: 'Conflict' },
        );
      harness.detectChanges();

      expect(el().querySelector('[role="alert"]')?.textContent).toContain(
        'conflita com outro agendamento',
      );
      expect(router.url).toBe('/agendamentos/novo');
      expect(el().querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
    });

    it('maps backend field errors on a 400 next to the matching fields', async () => {
      await preencherEEnviar();
      http.expectOne(AGENDAMENTOS).flush(
        {
          message: 'Dados inválidos. Verifique os campos informados.',
          errors: [
            { field: 'dataHoraInicio', message: 'A data e a hora de início são obrigatórias' },
            { field: 'servicoIds', message: 'Informe ao menos um serviço' },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      harness.detectChanges();

      expect(el().querySelector('[role="alert"]')?.textContent).toContain('Dados inválidos');
      expect(el().querySelector('#data-erro')?.textContent).toContain('obrigatórias');
      expect(el().textContent).toContain('Informe ao menos um serviço');
    });

    it('explains a 404 for a missing client or service', async () => {
      await preencherEEnviar();
      http
        .expectOne(AGENDAMENTOS)
        .flush({ message: 'Cliente não encontrado.' }, { status: 404, statusText: 'Not Found' });
      harness.detectChanges();

      expect(el().querySelector('[role="alert"]')?.textContent).toContain(
        'Cliente não encontrado.',
      );
    });

    it('redirects to the login page on a 401', async () => {
      await preencherEEnviar();
      http.expectOne(AGENDAMENTOS).flush(null, { status: 401, statusText: 'Unauthorized' });
      await harness.fixture.whenStable();

      expect(router.url).toContain('/login');
    });
  });

  describe('editing', () => {
    it('loads the appointment, keeping inactive services already in it, and updates with PUT', async () => {
      await open('/agendamentos/5/editar');
      carregarEdicao();

      expect(el().querySelector('h2')?.textContent).toContain('Editar agendamento');
      expect(
        el().querySelector<HTMLSelectElement>('#clienteId')!.selectedOptions[0].textContent,
      ).toContain('Carla');
      expect(el().querySelector<HTMLInputElement>('#data')!.value).toBe('2026-12-20');
      expect(el().querySelector<HTMLInputElement>('#hora')!.value).toBe('10:00');
      expect(el().querySelector<HTMLTextAreaElement>('#observacoes')!.value).toBe('obs');
      expect(checkboxes().map((c) => c.checked)).toEqual([true, false, true]);
      expect(el().textContent).toContain('(inativo)');
      expect(resumo()).toContain('110,00');
      expect(resumo()).toContain('75 min');

      type('hora', '14:30');
      marcar(1); // add Massagem
      submit();

      const req = http.expectOne(`${AGENDAMENTOS}/5`);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({
        clienteId: 1,
        dataHoraInicio: '2026-12-20T14:30:00-03:00',
        servicoIds: [10, 11, 12],
        observacoes: 'obs',
      });
      req.flush(existente({ dataHoraInicio: '2026-12-20T14:30:00-03:00' }));
      await harness.fixture.whenStable();
      expect(router.url).toBe('/agendamentos?data=2026-12-20');
    });

    it('does not shift the displayed time when the API returns a UTC instant', async () => {
      await open('/agendamentos/5/editar');
      carregarEdicao(existente({ dataHoraInicio: '2026-12-21T02:30:00Z' }));

      // 02:30 UTC is 23:30 on the previous day in São Paulo
      expect(el().querySelector<HTMLInputElement>('#data')!.value).toBe('2026-12-20');
      expect(el().querySelector<HTMLInputElement>('#hora')!.value).toBe('23:30');
    });

    it('allows editing a CONFIRMADO appointment', async () => {
      await open('/agendamentos/5/editar');
      carregarEdicao(existente({ status: 'CONFIRMADO' }));

      expect(el().querySelector('form')).not.toBeNull();
    });

    it.each(['CONCLUIDO', 'CANCELADO'] as const)(
      'blocks editing a %s appointment',
      async (status) => {
        await open('/agendamentos/5/editar');
        carregarEdicao(existente({ status }));

        expect(el().textContent).toContain('não pode ser editado');
        expect(el().querySelector('form')).toBeNull();
      },
    );

    it('informs when the appointment does not exist (404)', async () => {
      await open('/agendamentos/5/editar');
      carregar();
      http.expectOne(`${AGENDAMENTOS}/5`).flush(null, { status: 404, statusText: 'Not Found' });
      harness.detectChanges();

      expect(el().querySelector('[role="alert"]')?.textContent).toContain(
        'Agendamento não encontrado.',
      );
      expect(el().querySelector('form')).toBeNull();
    });

    it('shows the backend message when the edit conflicts with another appointment (409)', async () => {
      await open('/agendamentos/5/editar');
      carregarEdicao();

      submit();
      http
        .expectOne(`${AGENDAMENTOS}/5`)
        .flush(
          { message: 'O horário informado conflita com outro agendamento.' },
          { status: 409, statusText: 'Conflict' },
        );
      harness.detectChanges();

      expect(el().querySelector('[role="alert"]')?.textContent).toContain('conflita');
      expect(router.url).toBe('/agendamentos/5/editar');
    });
  });
});
