import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { CategoriaService } from '../categoria.service';
import { Categorias } from './categorias';

@Component({ template: '' })
class Stub {}

const URL = `${environment.apiUrl}/api/categorias-financeiras`;
const cat = (id: number, nome: string, tipo: string, ativa = true) => ({
  id,
  nome,
  tipo,
  ativa,
  dataCriacao: '',
  dataAtualizacao: '',
});
const TODAS = [
  cat(1, 'Serviços', 'RECEITA'),
  cat(2, 'Produtos', 'RECEITA', false),
  cat(3, 'Aluguel', 'DESPESA'),
  cat(4, 'Energia', 'DESPESA'),
];
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

describe('CategoriaService', () => {
  let service: CategoriaService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(CategoriaService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lists with tipo and incluirInativas only when asked', () => {
    service.listar().subscribe();
    expect(http.expectOne(URL).request.params.keys()).toEqual([]);
    http.match(() => true).forEach((r) => r.flush([]));
    service.listar('DESPESA', true).subscribe();
    const req = http.expectOne((r) => r.url === URL);
    expect(req.request.params.get('tipo')).toBe('DESPESA');
    expect(req.request.params.get('incluirInativas')).toBe('true');
    req.flush([]);
  });

  it('creates, renames (name only) and toggles activation', () => {
    service.criar({ nome: 'Nova', tipo: 'RECEITA' }).subscribe();
    const post = http.expectOne(URL);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ nome: 'Nova', tipo: 'RECEITA' });
    post.flush({});

    service.renomear(3, { nome: 'X' }).subscribe();
    const put = http.expectOne(`${URL}/3`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ nome: 'X' });
    put.flush({});

    service.alterarAtivacao(3, false).subscribe();
    const patch = http.expectOne(`${URL}/3/ativacao`);
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ ativa: false });
    patch.flush({});
  });
});

describe('Categorias', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement as HTMLElement;

  const abrir = async (lista = TODAS) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/categorias', Categorias);
    http.expectOne((r) => r.url === URL && r.params.get('incluirInativas') === 'true' && !r.params.has('tipo')).flush(lista);
    harness.detectChanges();
  };
  const nomes = () => Array.from(el().querySelectorAll('.item__nome')).map((n) => normalizar(n.textContent));
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.trim() === texto) as HTMLButtonElement;
  const clicar = (e: Element) => {
    (e as HTMLElement).click();
    harness.detectChanges();
  };
  const digitar = (id: string, valor: string) => {
    const c = el().querySelector<HTMLInputElement>(`#${id}`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    harness.detectChanges();
  };
  const linha = (id: number) => el().querySelector<HTMLElement>(`[data-categoria="${id}"]`)!;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'financeiro/categorias', component: Categorias }, { path: 'login', component: Stub }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    sessionStorage.clear();
  });

  it('loads once and shows revenue categories (active and inactive, with text status), switching to expenses without a new request', async () => {
    await abrir();
    expect(nomes()).toEqual(['Produtos', 'Serviços']);
    expect(normalizar(linha(2).textContent)).toContain('Inativa');
    expect(normalizar(linha(1).textContent)).toContain('Ativa');
    expect(botao('Receitas').getAttribute('aria-pressed')).toBe('true');

    clicar(botao('Despesas'));
    expect(nomes()).toEqual(['Aluguel', 'Energia']);
    expect(botao('Despesas').getAttribute('aria-pressed')).toBe('true');
  });

  it('hides inactive categories on request and offers no deletion', async () => {
    await abrir();
    clicar(el().querySelector('.inativas input')!);
    expect(nomes()).toEqual(['Serviços']);
    expect(Array.from(el().querySelectorAll('button')).some((b) => /exclu/i.test(b.textContent ?? ''))).toBe(false);
  });

  it('shows loading, empty and error states', async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/categorias', Categorias);
    expect(el().textContent).toContain('Carregando categorias');
    http.expectOne((r) => r.url === URL).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain('Não foi possível carregar as categorias');
    clicar(botao('Tentar novamente'));
    http.expectOne((r) => r.url === URL).flush([]);
    harness.detectChanges();
    expect(el().textContent).toContain('Nenhuma categoria de receita');
  });

  it('creates a category of the selected type, trims the name and keeps the list sorted', async () => {
    await abrir();
    clicar(botao('Despesas'));
    digitar('nova-categoria', '  Água ');
    clicar(botao('Criar categoria'));
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ nome: 'Água', tipo: 'DESPESA' });
    req.flush(cat(9, 'Água', 'DESPESA'));
    harness.detectChanges();
    expect(nomes()).toEqual(['Água', 'Aluguel', 'Energia']);
    expect((el().querySelector('#nova-categoria') as HTMLInputElement).value).toBe('');
    expect(el().querySelector('.success')!.textContent).toContain('criada');
  });

  it('validates the name and shows duplicate-name errors from the backend', async () => {
    await abrir();
    clicar(botao('Criar categoria'));
    expect(el().querySelector('.form-error')!.textContent).toContain('O nome é obrigatório.');
    http.expectNone((r) => r.method === 'POST');

    digitar('nova-categoria', 'Serviços');
    clicar(botao('Criar categoria'));
    http.expectOne(URL).flush({ message: 'Já existe uma categoria com este nome.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(el().querySelector('#nova-erro')!.textContent).toContain('Já existe uma categoria com este nome.');
    expect((el().querySelector('#nova-categoria') as HTMLInputElement).value).toBe('Serviços'); // input kept
  });

  it('renames sending only the name and keeps the type fixed', async () => {
    await abrir();
    clicar(linha(1).querySelector('button[aria-label="Renomear Serviços"]')!);
    expect(el().textContent).toContain('não pode ser alterado');
    digitar('nome-1', ' Atendimentos ');
    clicar(botao('Salvar nome'));
    const req = http.expectOne(`${URL}/1`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ nome: 'Atendimentos' });
    req.flush(cat(1, 'Atendimentos', 'RECEITA'));
    harness.detectChanges();
    expect(nomes()).toEqual(['Atendimentos', 'Produtos']);
  });

  it('shows a rename error and keeps the editor open', async () => {
    await abrir();
    clicar(linha(1).querySelector('button[aria-label="Renomear Serviços"]')!);
    digitar('nome-1', 'Produtos');
    clicar(botao('Salvar nome'));
    http.expectOne(`${URL}/1`).flush({ message: 'Já existe uma categoria com este nome.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(linha(1).querySelector('.alert')!.textContent).toContain('Já existe');
    expect(el().querySelector('#nome-1')).not.toBeNull();
  });

  it('asks for confirmation before deactivating, then deactivates', async () => {
    await abrir();
    clicar(linha(1).querySelector('button[aria-label="Desativar Serviços"]')!);
    http.expectNone((r) => r.url.includes('ativacao'));
    expect(el().textContent).toContain('Desativar “Serviços”?');
    clicar(botao('Confirmar desativação'));
    const req = http.expectOne(`${URL}/1/ativacao`);
    expect(req.request.body).toEqual({ ativa: false });
    req.flush(cat(1, 'Serviços', 'RECEITA', false));
    harness.detectChanges();
    expect(normalizar(linha(1).textContent)).toContain('Inativa');
    expect(el().querySelector('.success')!.textContent).toContain('desativada');
  });

  it('explains the conflict when an active recurring expense uses the category', async () => {
    await abrir();
    clicar(botao('Despesas'));
    clicar(linha(3).querySelector('button[aria-label="Desativar Aluguel"]')!);
    clicar(botao('Confirmar desativação'));
    http
      .expectOne(`${URL}/3/ativacao`)
      .flush({ message: 'A categoria é usada por uma despesa recorrente ativa.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(linha(3).querySelector('.alert')!.textContent).toContain('despesa recorrente ativa');
    expect(normalizar(linha(3).textContent)).toContain('Ativa');
  });

  it('reactivates an inactive category without confirmation', async () => {
    await abrir();
    clicar(linha(2).querySelector('button[aria-label="Ativar Produtos"]')!);
    const req = http.expectOne(`${URL}/2/ativacao`);
    expect(req.request.body).toEqual({ ativa: true });
    req.flush(cat(2, 'Produtos', 'RECEITA'));
    harness.detectChanges();
    expect(normalizar(linha(2).textContent)).toContain('Ativa');
  });
});
