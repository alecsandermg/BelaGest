import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { mensagemDeErro, ServicoService } from './servico.service';

const URL = `${environment.apiUrl}/api/servicos`;

describe('ServicoService', () => {
  let service: ServicoService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ServicoService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lists active or all services with the expected query', () => {
    service.listar().subscribe();
    const active = http.expectOne(URL);
    expect(active.request.method).toBe('GET');
    active.flush([]);
    service.listar(true).subscribe();
    const request = http.expectOne(`${URL}?incluirInativos=true`);
    expect(request.request.method).toBe('GET');
    request.flush([]);
  });

  it('sends the proper endpoints and payloads', () => {
    const dados = { nome: 'Corte', descricao: null, preco: 25.5, duracaoMinutos: 30 };
    service.buscar(2).subscribe();
    const get = http.expectOne(`${URL}/2`);
    expect(get.request.method).toBe('GET');
    get.flush({});
    service.cadastrar(dados).subscribe();
    const post = http.expectOne(URL);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual(dados);
    post.flush({});
    service.atualizar(2, dados).subscribe();
    const put = http.expectOne(`${URL}/2`);
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual(dados);
    put.flush({});
    service.desativar(2).subscribe();
    const del = http.expectOne(`${URL}/2`);
    expect(del.request.method).toBe('DELETE');
    del.flush(null);
    service.alterarAtivacao(2, true).subscribe();
    const patch = http.expectOne(`${URL}/2/ativacao`);
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ ativo: true });
    patch.flush({});
  });

  it('translates not found and network failures', () => {
    expect(mensagemDeErro(new HttpErrorResponse({ status: 404 }), 'carregar')).toContain(
      'não encontrado',
    );
    expect(mensagemDeErro(new HttpErrorResponse({ status: 0 }), 'salvar')).toContain('conectar');
  });
});
