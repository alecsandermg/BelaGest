import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../../core/interceptors/auth.interceptor';
import { Login } from '../login/login';
import { Cadastro, formatarTelefone } from './cadastro';

const URL = `${environment.apiUrl}/api/usuarios`;

const VALIDOS: Record<string, string> = {
  nome: ' Ana Souza ',
  nomeNegocio: 'Studio Ana',
  email: ' ana@exemplo.com ',
  telefone: '11999990000',
  senha: 'segredo123',
  confirmacao: 'segredo123',
};

describe('Cadastro', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement as HTMLElement;
  const input = (id: string) => el().querySelector<HTMLInputElement>(`#${id}`)!;
  const botao = () => el().querySelector<HTMLButtonElement>('[type="submit"]')!;
  const preencher = (valores: Record<string, string> = {}) => {
    for (const [id, valor] of Object.entries({ ...VALIDOS, ...valores })) {
      input(id).value = valor;
      input(id).dispatchEvent(new Event('input'));
    }
  };
  const enviar = () => {
    el().querySelector('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  };
  const responder = (status: number, corpo: object | null = null) => {
    http.expectOne(URL).flush(corpo, { status, statusText: 'x' });
    harness.detectChanges();
  };

  beforeEach(async () => {
    sessionStorage.clear();
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Login },
          { path: 'cadastro', component: Cadastro },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/cadastro');
  });

  afterEach(() => http.verify());

  it('renders every field of the registration contract', () => {
    const rotulos = Array.from(el().querySelectorAll('label')).map((l) => l.textContent);
    expect(rotulos).toEqual([
      'Nome completo',
      'Nome do negócio (opcional)',
      'E-mail',
      'Telefone (opcional)',
      'Senha',
      'Confirmar senha',
    ]);
  });

  it('requires the mandatory fields, rejecting blank ones', () => {
    preencher({ nome: '   ', email: '', senha: '        ', confirmacao: '', telefone: '' });
    enviar();

    for (const mensagem of [
      'Informe seu nome completo.',
      'Informe seu e-mail.',
      'Crie uma senha.',
      'Confirme sua senha.',
    ]) {
      expect(el().textContent).toContain(mensagem);
    }
    expect(input('nome').getAttribute('aria-invalid')).toBe('true');
    http.expectNone(URL);
  });

  it.each([
    [{ email: 'invalido' }, 'Informe um e-mail válido.'],
    [{ confirmacao: 'outrasenha' }, 'As senhas não coincidem.'],
    [{ senha: 'curta12', confirmacao: 'curta12' }, 'no mínimo 8 caracteres'],
    [{ senha: 'é'.repeat(37), confirmacao: 'é'.repeat(37) }, 'no máximo 72 bytes'],
    [{ telefone: '99999' }, 'telefone com DDD'],
    [{ telefone: '+1 555 123 4567 89' }, 'telefone com DDD'],
    [{ nome: 'a'.repeat(121) }, 'no máximo 120 caracteres'],
  ])('blocks %o', (valores, mensagem) => {
    preencher(valores);
    enviar();

    expect(el().textContent).toContain(mensagem);
    http.expectNone(URL);
  });

  it('formats Brazilian phone numbers and leaves anything else as typed', () => {
    expect(formatarTelefone('11999990000')).toBe('(11) 99999-0000');
    expect(formatarTelefone('1133334444')).toBe('(11) 3333-4444');
    expect(formatarTelefone('+55 11 99999')).toBe('+55 11 99999');
  });

  it('sends only the contract fields, without a token, then confirms on the login screen', async () => {
    sessionStorage.setItem('belagest.access_token', 'outro');
    sessionStorage.setItem('belagest.access_token_expires_at', String(Date.now() + 60000));
    preencher();
    enviar();

    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.has('Authorization')).toBe(false);
    expect(req.request.body).toEqual({
      nome: 'Ana Souza',
      email: 'ana@exemplo.com',
      senha: 'segredo123',
      telefone: '(11) 99999-0000',
      nomeNegocio: 'Studio Ana',
    });
    sessionStorage.clear();
    req.flush({ id: 1 }, { status: 201, statusText: 'Created' });
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).toBe('/login');
    expect(el().querySelector('[role="status"]')!.textContent).toContain('Conta criada com sucesso');
    expect(sessionStorage.length + localStorage.length).toBe(0);
  });

  it('sends blank optional fields as null', () => {
    preencher({ telefone: '', nomeNegocio: '  ' });
    enviar();

    const req = http.expectOne(URL);
    expect(req.request.body.telefone).toBeNull();
    expect(req.request.body.nomeNegocio).toBeNull();
    req.flush(null, { status: 500, statusText: 'x' });
  });

  it('shows backend validation errors next to the fields until they are edited', () => {
    preencher();
    enviar();
    responder(400, { errors: [{ field: 'email', message: 'Informe um e-mail válido' }] });

    expect(el().querySelector('#email-error')!.textContent).toContain('Informe um e-mail válido');
    preencher({ email: 'nova@exemplo.com' });
    harness.detectChanges();
    expect(el().querySelector('#email-error')).toBeNull();
  });

  it('reports an already registered email and keeps the data', () => {
    preencher();
    enviar();
    responder(409, { message: 'Este e-mail já está cadastrado.' });

    expect(el().querySelector('#email-error')!.textContent).toContain('já está cadastrado');
    expect(input('nome').value).toBe(VALIDOS['nome']);
    expect(botao().disabled).toBe(false);
  });

  it.each([0, 500])('hides technical details on status %s', (status) => {
    preencher();
    enviar();
    responder(status || 503, { message: 'java.sql.SQLException' });

    expect(el().querySelector('[role="alert"]')!.textContent).toContain('temporariamente indisponível');
    expect(el().textContent).not.toContain('SQLException');
  });

  it('submits only once while the request is in progress', () => {
    preencher();
    enviar();
    enviar();

    expect(botao().disabled).toBe(true);
    expect(botao().textContent).toContain('Criando conta...');
    responder(500);
  });

  it('links to the login screen and back', async () => {
    el().querySelector<HTMLAnchorElement>('a[href="/login"]')!.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toBe('/login');
    expect(el().querySelector('[role="status"]')).toBeNull();

    el().querySelector<HTMLAnchorElement>('a[href="/cadastro"]')!.click();
    await harness.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/cadastro');
  });
});
