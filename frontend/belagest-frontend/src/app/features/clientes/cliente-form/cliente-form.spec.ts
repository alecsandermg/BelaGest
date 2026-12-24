import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { ClienteForm, notBlank, pastDate } from './cliente-form';

@Component({ template: '' })
class Stub {}

const URL = `${environment.apiUrl}/api/clientes`;

describe('validators', () => {
  it('notBlank rejects whitespace only', () => {
    expect(notBlank(new FormControl('   '))).toEqual({ required: true });
    expect(notBlank(new FormControl(' a '))).toBeNull();
    expect(notBlank(new FormControl(''))).toBeNull();
  });

  it('pastDate accepts only dates before today', () => {
    expect(pastDate(new FormControl('1990-05-01'))).toBeNull();
    expect(pastDate(new FormControl(''))).toBeNull();
    expect(pastDate(new FormControl('2999-01-01'))).toEqual({ past: true });
    const d = new Date();
    const today = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    expect(pastDate(new FormControl(today))).toEqual({ past: true });
  });
});

describe('ClienteForm', () => {
  let http: HttpTestingController;
  let router: Router;
  let harness: RouterTestingHarness;

  const el = () => harness.routeNativeElement!;
  const open = async (url: string) => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
  };
  const type = (id: string, value: string) => {
    const input = el().querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };
  const submit = () => {
    el().querySelector('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'clientes/novo', component: ClienteForm },
          { path: 'clientes/:id/editar', component: ClienteForm },
          { path: 'clientes/:id', component: Stub },
          { path: 'clientes', component: Stub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => http.verify());

  it('shows Portuguese required messages and does not call the API', async () => {
    await open('/clientes/novo');
    submit();

    expect(el().textContent).toContain('O nome é obrigatório.');
    expect(el().textContent).toContain('O telefone é obrigatório.');
    http.expectNone(URL);
  });

  it('validates e-mail, max lengths and future birth date', async () => {
    await open('/clientes/novo');
    type('nome', 'a'.repeat(121));
    type('telefone', '1'.repeat(21));
    type('email', 'invalido');
    type('dataNascimento', '2999-01-01');
    submit();

    const text = el().textContent;
    expect(text).toContain('no máximo 120 caracteres');
    expect(text).toContain('no máximo 20 caracteres');
    expect(text).toContain('Informe um e-mail válido.');
    expect(text).toContain('deve estar no passado');
  });

  it('creates a client, normalizing optional fields to null, and navigates to details', async () => {
    await open('/clientes/novo');
    type('nome', '  Ana  ');
    type('telefone', '11999990000');
    submit();

    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      nome: 'Ana',
      telefone: '11999990000',
      email: null,
      dataNascimento: null,
      observacoes: null,
    });
    req.flush({ id: 9 });
    await harness.fixture.whenStable();

    expect(router.url).toBe('/clientes/9');
  });

  it('loads data in edit mode and updates with PUT', async () => {
    await open('/clientes/4/editar');
    http.expectOne(`${URL}/4`).flush({
      id: 4,
      nome: 'Bia',
      telefone: '2222',
      email: 'bia@x.com',
      dataNascimento: '1990-02-03',
      observacoes: 'obs',
      dataCriacao: '',
      dataAtualizacao: '',
    });
    harness.detectChanges();

    expect(el().querySelector<HTMLInputElement>('#nome')!.value).toBe('Bia');
    expect(el().querySelector<HTMLInputElement>('#dataNascimento')!.value).toBe('1990-02-03');

    type('telefone', '3333');
    submit();
    const req = http.expectOne(`${URL}/4`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body.telefone).toBe('3333');
    expect(req.request.body.email).toBe('bia@x.com');
    req.flush({ id: 4 });
    await harness.fixture.whenStable();

    expect(router.url).toBe('/clientes/4');
  });

  it('informs when the client is not found in edit mode', async () => {
    await open('/clientes/4/editar');
    http.expectOne(`${URL}/4`).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();

    expect(el().textContent).toContain('Cliente não encontrada.');
    expect(el().querySelector('form')).toBeNull();
  });

  it('shows backend field errors on a 400 and re-enables the form', async () => {
    await open('/clientes/novo');
    type('nome', 'Ana');
    type('telefone', '1');
    submit();
    http.expectOne(URL).flush(
      { errors: [{ field: 'email', message: 'Informe um e-mail válido' }] },
      { status: 400, statusText: 'Bad Request' },
    );
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Verifique os dados');
    expect(el().querySelector('#email-erro')?.textContent).toContain('Informe um e-mail válido');
    expect(el().querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
  });

  it('shows a generic error on server failure and stays on the form', async () => {
    await open('/clientes/novo');
    type('nome', 'Ana');
    type('telefone', '1');
    submit();
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Não foi possível salvar');
    expect(router.url).toBe('/clientes/novo');
  });
});
