import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { ClienteService, mensagemDeErro } from './cliente.service';

const URL = `${environment.apiUrl}/api/clientes`;

describe('ClienteService', () => {
  let service: ClienteService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(ClienteService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists clients with GET /api/clientes', () => {
    service.listar().subscribe((r) => expect(r).toEqual([]));
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('GET');
    req.flush([]);
  });

  it('fetches one client', () => {
    service.buscar(7).subscribe();
    const req = http.expectOne(`${URL}/7`);
    expect(req.request.method).toBe('GET');
    req.flush({});
  });

  it('creates with POST and the request body', () => {
    const dados = { nome: 'Ana', telefone: '1', email: null, dataNascimento: null, observacoes: null };
    service.cadastrar(dados).subscribe();
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(dados);
    req.flush({});
  });

  it('updates with PUT', () => {
    const dados = { nome: 'Ana', telefone: '1', email: null, dataNascimento: null, observacoes: null };
    service.atualizar(3, dados).subscribe();
    const req = http.expectOne(`${URL}/3`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(dados);
    req.flush({});
  });

  it('deletes with DELETE', () => {
    service.excluir(3).subscribe();
    const req = http.expectOne(`${URL}/3`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
  });
});

describe('mensagemDeErro', () => {
  const err = (status: number) => new HttpErrorResponse({ status });

  it('explains 404', () => {
    expect(mensagemDeErro(err(404), 'carregar')).toBe('Cliente não encontrada.');
  });

  it('explains 409 on delete as associated anamnesis', () => {
    expect(mensagemDeErro(err(409), 'excluir')).toContain('anamnese');
  });

  it('handles network and server failures generically', () => {
    expect(mensagemDeErro(err(0), 'carregar')).toContain('conectar');
    expect(mensagemDeErro(err(500), 'salvar')).toContain('salvar a cliente');
  });
});
