import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { DespesaRecorrente, DespesaRecorrenteService } from '../despesa-recorrente.service';
import { DespesasRecorrentes } from './despesas-recorrentes';

@Component({ template: '' })
class Stub {}

const API = environment.apiUrl;
const URL = `${API}/api/despesas-recorrentes`;

const rec = (id: number, extra: Partial<DespesaRecorrente> = {}): DespesaRecorrente => ({
  id,
  descricao: `Aluguel ${id}`,
  valor: 1500.5,
  categoriaId: 2,
  categoriaNome: 'Aluguel',
  diaVencimento: 10,
  antecedenciaDias: 5,
  competenciaInicio: '2026-03-01',
  competenciaFim: null,
  ativa: true,
  dataDesativacao: null,
  dataCriacao: '2026-01-01T10:00:00-03:00',
  dataAtualizacao: '2026-01-01T10:00:00-03:00',
  ...extra,
});
const categorias = [
  { id: 1, nome: 'Serviços', tipo: 'RECEITA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 2, nome: 'Aluguel', tipo: 'DESPESA', ativa: true, dataCriacao: '', dataAtualizacao: '' },
  { id: 3, nome: 'Antiga', tipo: 'DESPESA', ativa: false, dataCriacao: '', dataAtualizacao: '' },
];
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

describe('DespesaRecorrenteService', () => {
  let service: DespesaRecorrenteService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(DespesaRecorrenteService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('uses the backend endpoints and verbs', () => {
    service.listar().subscribe();
    expect(http.expectOne(URL).request.params.keys()).toEqual([]);
    http.match(() => true).forEach((r) => r.flush([]));
    service.listar(false).subscribe();
    const filtrada = http.expectOne((r) => r.url === URL);
    expect(filtrada.request.params.get('ativa')).toBe('false');
    filtrada.flush([]);

    service.buscar(4).subscribe();
    expect(http.expectOne(`${URL}/4`).request.method).toBe('GET');
    http.match(() => true).forEach((r) => r.flush({}));

    const dados = { descricao: 'x', valor: 1, categoriaId: 2, diaVencimento: 5, antecedenciaDias: 5, dataInicio: '2026-03-01' };
    service.criar(dados).subscribe();
    const post = http.expectOne(URL);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual(dados);
    post.flush({});
    service.atualizar(4, dados).subscribe();
    expect(http.expectOne(`${URL}/4`).request.method).toBe('PUT');
    http.match(() => true).forEach((r) => r.flush({}));
    service.desativar(4).subscribe();
    const patch = http.expectOne(`${URL}/4/desativacao`);
    expect(patch.request.method).toBe('PATCH');
    patch.flush({});
  });
});

describe('DespesasRecorrentes', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement as HTMLElement;
  const abrir = async (lista: DespesaRecorrente[] = [rec(1)]) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/despesas-recorrentes', DespesasRecorrentes);
    http.expectOne((r) => r.url === `${API}/api/categorias-financeiras` && r.params.get('tipo') === 'DESPESA').flush(categorias.filter((c) => c.tipo === 'DESPESA'));
    http.expectOne((r) => r.url === URL && !r.params.has('ativa')).flush(lista);
    harness.detectChanges();
  };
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
  const campo = (id: string) => el().querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
  const enviar = () => {
    el().querySelector<HTMLButtonElement>('form button[type="submit"]')!.click();
    harness.detectChanges();
  };
  const erros = () => Array.from(el().querySelectorAll('.form-error')).map((e) => normalizar(e.textContent));
  const preencher = () => {
    definir('rec-descricao', '  Internet ');
    definir('rec-valor', '99.9');
    definir('rec-categoria', '2');
    definir('rec-dia', '15');
  };

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-10T15:00:00Z'));
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'financeiro/despesas-recorrentes', component: DespesasRecorrentes }, { path: 'login', component: Stub }]),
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

  it('lists the recurring expenses with the API fields', async () => {
    await abrir([
      rec(1, { competenciaFim: '2026-12-01' }),
      rec(2, { ativa: false, dataDesativacao: '2026-06-01T10:00:00-03:00', antecedenciaDias: 0, descricao: 'Internet' }),
    ]);
    const meta = (id: number) =>
      Object.fromEntries(
        Array.from(el().querySelectorAll(`[data-recorrente="${id}"] .item__meta > div`)).map((d) => [
          normalizar(d.querySelector('dt')!.textContent),
          normalizar(d.querySelector('dd')!.textContent),
        ]),
      );
    const um = normalizar(el().querySelector('[data-recorrente="1"]')!.textContent);
    expect(um).toContain('Aluguel 1');
    expect(um).toContain('R$ 1.500,50');
    expect(um).toContain('Ativa');
    expect(meta(1)).toEqual({
      Vencimento: 'Todo dia 10',
      Gerada: '5 dia(s) antes',
      'Primeira competência': '03/2026',
      'Última competência': '12/2026',
    });
    expect(meta(2)).toMatchObject({ Gerada: 'No dia do vencimento', 'Última competência': 'Sem data final' });
    const dois = normalizar(el().querySelector('[data-recorrente="2"]')!.textContent);
    expect(dois).toContain('Desativada');
    expect(dois).toContain('não pode ser editada nem reativada');
    expect(el().querySelector('[data-recorrente="2"] button')).toBeNull();
  });

  it('shows loading, empty and error states, and filters through the ativa parameter', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/despesas-recorrentes', DespesasRecorrentes);
    http.expectOne((r) => r.url.includes('categorias-financeiras')).flush([]);
    expect(el().textContent).toContain('Carregando despesas recorrentes');
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain('Não foi possível carregar as despesas recorrentes');
    clicar(botao('Tentar novamente'));
    http.expectOne(URL).flush([]);
    harness.detectChanges();
    expect(el().textContent).toContain('Nenhuma despesa recorrente');

    clicar(botao('Ativas'));
    http.expectOne((r) => r.url === URL && r.params.get('ativa') === 'true').flush([rec(1)]);
    clicar(botao('Inativas'));
    http.expectOne((r) => r.url === URL && r.params.get('ativa') === 'false').flush([]);
  });

  it('creates with the default advance of 5 days, only active expense categories, and reloads', async () => {
    await abrir();
    clicar(botao('Nova despesa recorrente'));
    expect((campo('rec-antecedencia') as HTMLInputElement).value).toBe('5');
    expect(Array.from(el().querySelectorAll('#rec-categoria option')).map((o) => normalizar(o.textContent))).toEqual(['Selecione', 'Aluguel']);
    preencher();
    definir('rec-inicio', '2026-12-01');
    enviar();

    const req = http.expectOne((r) => r.url === URL && r.method === 'POST');
    expect(req.request.body).toEqual({
      descricao: 'Internet',
      valor: 99.9,
      categoriaId: 2,
      diaVencimento: 15,
      antecedenciaDias: 5,
      dataInicio: '2026-12-01',
    });
    req.flush(rec(9));
    http.expectOne((r) => r.url === URL && r.method === 'GET').flush([rec(9)]);
    harness.detectChanges();
    expect(el().querySelector('form')).toBeNull();
    expect(el().querySelector('.success')!.textContent).toContain('criada');
  });

  it('sends a custom advance and an end date', async () => {
    await abrir();
    clicar(botao('Nova despesa recorrente'));
    preencher();
    definir('rec-antecedencia', '0');
    definir('rec-inicio', '2026-12-01');
    definir('rec-fim', '2027-06-30');
    enviar();
    const req = http.expectOne((r) => r.method === 'POST');
    expect(req.request.body.antecedenciaDias).toBe(0);
    expect(req.request.body.dataFim).toBe('2027-06-30');
    req.flush(rec(9));
    http.match(() => true);
  });

  it('validates required fields, amount, due day 1-28, advance and date order without calling the API', async () => {
    await abrir();
    clicar(botao('Nova despesa recorrente'));
    definir('rec-inicio', '');
    enviar();
    expect(erros()).toEqual([
      'A descrição é obrigatória.',
      'O valor é obrigatório.',
      'Selecione uma categoria de despesa.',
      'O dia de vencimento é obrigatório.',
      'A data de início é obrigatória.',
    ]);

    preencher();
    definir('rec-valor', '0');
    definir('rec-dia', '29');
    definir('rec-antecedencia', '29');
    definir('rec-inicio', '2026-12-10');
    definir('rec-fim', '2026-12-01');
    enviar();
    expect(erros()).toEqual([
      'Informe um valor maior que zero, com até 8 dígitos inteiros e 2 casas decimais.',
      'O dia de vencimento deve estar entre 1 e 28.',
      'A antecedência deve estar entre 0 e 28 dias.',
      'A data final não pode ser anterior à data de início.',
    ]);
    definir('rec-dia', '0');
    expect(erros()).toContain('O dia de vencimento deve estar entre 1 e 28.');
    http.expectNone((r) => r.method === 'POST');
  });

  it('keeps the form and shows the backend error and field errors', async () => {
    await abrir();
    clicar(botao('Nova despesa recorrente'));
    preencher();
    definir('rec-inicio', '2026-12-01');
    enviar();
    http
      .expectOne((r) => r.method === 'POST')
      .flush(
        { message: 'Dados inválidos', errors: [{ field: 'descricao', message: 'Descrição inválida.' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    harness.detectChanges();
    expect(el().querySelector('form .alert')!.textContent).toContain('Dados inválidos');
    expect(erros()).toContain('Descrição inválida.');
    expect((campo('rec-descricao') as HTMLInputElement).value).toBe('  Internet ');

    definir('rec-descricao', 'Internet fibra');
    enviar();
    http.expectOne((r) => r.method === 'POST').flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().querySelector('form .alert')!.textContent).toContain('Não foi possível salvar a despesa recorrente');
  });

  it('edits an active expense: prefills the form, turns the last competence into its month end, and warns that generated expenses stay', async () => {
    await abrir([rec(1, { competenciaFim: '2026-08-01', antecedenciaDias: 3 })]);
    clicar(el().querySelector('button[aria-label="Editar Aluguel 1"]')!);
    expect(el().textContent).toContain('despesas já geradas não são modificadas');
    expect((campo('rec-descricao') as HTMLInputElement).value).toBe('Aluguel 1');
    expect((campo('rec-categoria') as HTMLSelectElement).value).toBe('2');
    expect((campo('rec-inicio') as HTMLInputElement).value).toBe('2026-03-01');
    expect((campo('rec-fim') as HTMLInputElement).value).toBe('2026-08-31');

    definir('rec-valor', '1600');
    enviar();
    const req = http.expectOne((r) => r.url === `${URL}/1` && r.method === 'PUT');
    expect(req.request.body).toEqual({
      descricao: 'Aluguel 1',
      valor: 1600,
      categoriaId: 2,
      diaVencimento: 10,
      antecedenciaDias: 3,
      dataInicio: '2026-03-01',
      dataFim: '2026-08-31',
    });
    req.flush(rec(1));
    http.expectOne((r) => r.url === URL && r.method === 'GET').flush([rec(1)]);
    harness.detectChanges();
    expect(el().querySelector('.success')!.textContent).toContain('não foram alteradas');
  });

  it('shows a conflict when the edit does not cover generated competences', async () => {
    await abrir();
    clicar(el().querySelector('button[aria-label="Editar Aluguel 1"]')!);
    enviar();
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ message: 'A alteração deixaria de cobrir competências já geradas.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(el().querySelector('form .alert')!.textContent).toContain('competências já geradas');
    expect(el().querySelector('form')).not.toBeNull();
  });

  it('forces choosing an active category when the current one is inactive', async () => {
    await abrir([rec(1, { categoriaId: 3, categoriaNome: 'Antiga' })]);
    clicar(el().querySelector('button[aria-label="Editar Aluguel 1"]')!);
    expect((campo('rec-categoria') as HTMLSelectElement).value).toBe('');
    enviar();
    expect(erros()).toContain('Selecione uma categoria de despesa.');
  });

  it('explains what deactivating does and deactivates only after confirmation', async () => {
    await abrir();
    clicar(el().querySelector('button[aria-label="Desativar Aluguel 1"]')!);
    http.expectNone((r) => r.url.includes('desativacao'));
    expect(normalizar(el().querySelector('.painel')!.textContent)).toContain('não são canceladas');
    clicar(botao('Confirmar desativação'));
    const req = http.expectOne(`${URL}/1/desativacao`);
    expect(req.request.method).toBe('PATCH');
    req.flush(rec(1, { ativa: false }));
    http.expectOne((r) => r.url === URL && r.method === 'GET').flush([rec(1, { ativa: false, dataDesativacao: '2026-12-10T10:00:00-03:00' })]);
    harness.detectChanges();
    expect(el().querySelector('.success')!.textContent).toContain('continuam como estão');
    expect(el().querySelector('[data-recorrente="1"] button')).toBeNull();
  });

  it('shows a deactivation error and can go back', async () => {
    await abrir();
    clicar(el().querySelector('button[aria-label="Desativar Aluguel 1"]')!);
    clicar(botao('Confirmar desativação'));
    http.expectOne(`${URL}/1/desativacao`).flush({ message: 'A despesa recorrente já está desativada.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(el().querySelector('.item .alert')!.textContent).toContain('já está desativada');
    clicar(botao('Voltar'));
    expect(el().querySelector('.painel')).toBeNull();
  });
});
