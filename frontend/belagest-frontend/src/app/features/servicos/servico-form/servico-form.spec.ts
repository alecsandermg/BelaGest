import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { ServicoDetail } from '../servico-detail/servico-detail';
import { duracaoValida, precoValido, ServicoForm } from './servico-form';

@Component({ template: '' })
class Stub {}
const URL = `${environment.apiUrl}/api/servicos`;

describe('validadores de serviço', () => {
  it('enforces price precision and backend bounds', () => {
    for (const value of [0, -1, 0.001, 12.345, 100000000]) {
      expect(precoValido(new FormControl(value))).toEqual({ preco: true });
    }
    for (const value of [0.01, 0.29, 99999999.99]) {
      expect(precoValido(new FormControl(value))).toBeNull();
    }
  });
  it('requires a positive 32-bit integer duration', () => {
    for (const value of [0, -1, 1.5, 2147483648]) {
      expect(duracaoValida(new FormControl(value))).toEqual({ duracao: true });
    }
    expect(duracaoValida(new FormControl(2147483647))).toBeNull();
  });
});

describe('ServicoForm', () => {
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
          { path: 'servicos/novo', component: ServicoForm },
          { path: 'servicos/:id/editar', component: ServicoForm },
          { path: 'servicos/:id', component: ServicoDetail },
          { path: 'servicos', component: Stub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });
  afterEach(() => http.verify());

  it('shows Portuguese validation messages and prevents invalid submissions', async () => {
    await open('/servicos/novo');
    submit();
    expect(el().textContent).toContain('O nome é obrigatório.');
    expect(el().textContent).toContain('O preço é obrigatório.');
    expect(el().textContent).toContain('A duração é obrigatória.');
    type('nome', ' '.repeat(2));
    type('preco', '1.234');
    type('duracaoMinutos', '1.5');
    submit();
    expect(el().textContent).toContain('O nome é obrigatório.');
    expect(el().textContent).toContain('2 casas decimais');
    expect(el().textContent).toContain('duração inteira');
    type('nome', 'a'.repeat(121));
    submit();
    expect(el().textContent).toContain('no máximo 120 caracteres');
    http.expectNone(URL);
  });

  it('creates a service and navigates to details with success feedback', async () => {
    await open('/servicos/novo');
    type('nome', ' Corte ');
    type('preco', '35.5');
    type('duracaoMinutos', '30');
    submit();
    const req = http.expectOne(URL);
    expect(req.request.body).toEqual({
      nome: 'Corte',
      descricao: null,
      preco: 35.5,
      duracaoMinutos: 30,
    });
    req.flush({ id: 8 });
    await harness.fixture.whenStable();
    expect(router.url).toBe('/servicos/8');
    http
      .expectOne(`${URL}/8`)
      .flush({
        id: 8,
        nome: 'Corte',
        descricao: null,
        preco: 35.5,
        duracaoMinutos: 30,
        ativo: true,
        dataCriacao: '2026-01-01T10:00:00',
        dataAtualizacao: '2026-01-01T10:00:00',
      });
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço cadastrado com sucesso');
  });

  it('loads inactive services and updates only editable fields', async () => {
    await open('/servicos/4/editar');
    expect(el().querySelector('form')).toBeNull();
    http
      .expectOne(`${URL}/4`)
      .flush({
        id: 4,
        nome: 'Corte',
        descricao: 'Teste',
        preco: 40,
        duracaoMinutos: 60,
        ativo: false,
      });
    harness.detectChanges();
    expect(el().querySelector<HTMLInputElement>('#nome')!.value).toBe('Corte');
    type('preco', '45');
    submit();
    const req = http.expectOne(`${URL}/4`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      nome: 'Corte',
      descricao: 'Teste',
      preco: 45,
      duracaoMinutos: 60,
    });
    req.flush({ id: 4 });
    await harness.fixture.whenStable();
    expect(router.url).toBe('/servicos/4');
    http
      .expectOne(`${URL}/4`)
      .flush({
        id: 4,
        nome: 'Corte',
        descricao: 'Teste',
        preco: 45,
        duracaoMinutos: 60,
        ativo: false,
        dataCriacao: '2026-01-01T10:00:00',
        dataAtualizacao: '2026-01-01T10:00:00',
      });
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço atualizado com sucesso');
  });

  it('shows load and backend field errors', async () => {
    await open('/servicos/4/editar');
    http.expectOne(`${URL}/4`).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço não encontrado');
    el().querySelector<HTMLButtonElement>('.state--error button')!.click();
    http
      .expectOne(`${URL}/4`)
      .flush({ nome: 'Corte', descricao: null, preco: 10, duracaoMinutos: 30 });
    harness.detectChanges();
    submit();
    http
      .expectOne(`${URL}/4`)
      .flush(
        { errors: [{ field: 'preco', message: 'Preço inválido' }] },
        { status: 400, statusText: 'Bad Request' },
      );
    harness.detectChanges();
    expect(el().textContent).toContain('Preço inválido');
    expect(el().querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
  });
});
