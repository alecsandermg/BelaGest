import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { AgendamentoService, mensagemDeErro, naoAutorizado } from './agendamento.service';

const URL = `${environment.apiUrl}/api/agendamentos`;

describe('AgendamentoService', () => {
  let service: AgendamentoService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AgendamentoService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists a period with inicio and fim query parameters', () => {
    const inicio = '2026-12-07T00:00:00-03:00';
    const fim = '2026-12-14T00:00:00-03:00';
    service.listarPorPeriodo(inicio, fim).subscribe((r) => expect(r).toEqual([]));

    const req = http.expectOne((r) => r.url === URL);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('inicio')).toBe(inicio);
    expect(req.request.params.get('fim')).toBe(fim);
    expect(req.request.params.keys().sort()).toEqual(['fim', 'inicio']);
    req.flush([]);
  });

  it('fetches one appointment', () => {
    service.buscar(7).subscribe();
    const req = http.expectOne(`${URL}/7`);
    expect(req.request.method).toBe('GET');
    req.flush({});
  });

  it('creates with POST and the request body', () => {
    const dados = {
      clienteId: 1,
      dataHoraInicio: '2026-12-20T10:00:00-03:00',
      servicoIds: [10, 11],
      observacoes: null,
    };
    service.criar(dados).subscribe();
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(dados);
    req.flush({});
  });

  it('updates with PUT', () => {
    const dados = {
      clienteId: 1,
      dataHoraInicio: '2026-12-20T10:00:00-03:00',
      servicoIds: [10],
      observacoes: 'x',
    };
    service.atualizar(3, dados).subscribe();
    const req = http.expectOne(`${URL}/3`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(dados);
    req.flush({});
  });

  it('changes status with PATCH, sending the reason only when informed', () => {
    service.alterarStatus(3, 'CONFIRMADO').subscribe();
    const confirmar = http.expectOne(`${URL}/3/status`);
    expect(confirmar.request.method).toBe('PATCH');
    expect(confirmar.request.body).toEqual({ status: 'CONFIRMADO' });
    confirmar.flush({});

    service.alterarStatus(3, 'CANCELADO', 'Cliente desistiu').subscribe();
    const cancelar = http.expectOne(`${URL}/3/status`);
    expect(cancelar.request.body).toEqual({ status: 'CANCELADO', motivo: 'Cliente desistiu' });
    cancelar.flush({});

    service.alterarStatus(3, 'CANCELADO', '').subscribe();
    const semMotivo = http.expectOne(`${URL}/3/status`);
    expect(semMotivo.request.body).toEqual({ status: 'CANCELADO' });
    semMotivo.flush({});
  });
});

describe('mensagemDeErro', () => {
  const err = (status: number, message?: string) =>
    new HttpErrorResponse({ status, error: message ? { message } : null });

  it('explains 401 and flags it as unauthorized', () => {
    expect(mensagemDeErro(err(401), 'carregar')).toContain('sessão expirou');
    expect(naoAutorizado(err(401))).toBe(true);
    expect(naoAutorizado(err(500))).toBe(false);
  });

  it('uses the backend message for 404, 409 and 400 when available', () => {
    expect(mensagemDeErro(err(404, 'Cliente não encontrado.'), 'salvar')).toBe(
      'Cliente não encontrado.',
    );
    expect(
      mensagemDeErro(err(409, 'O horário informado conflita com outro agendamento.'), 'salvar'),
    ).toBe('O horário informado conflita com outro agendamento.');
    expect(mensagemDeErro(err(400, 'Informe ao menos um serviço.'), 'salvar')).toBe(
      'Informe ao menos um serviço.',
    );
  });

  it('falls back to Portuguese defaults', () => {
    expect(mensagemDeErro(err(404), 'carregar')).toBe('Agendamento não encontrado.');
    expect(mensagemDeErro(err(409), 'status')).toContain('conflita');
    expect(mensagemDeErro(err(400), 'salvar')).toContain('Verifique os dados');
    expect(mensagemDeErro(err(0), 'carregar')).toContain('conectar');
    expect(mensagemDeErro(err(500), 'salvar')).toContain('salvar o agendamento');
    expect(mensagemDeErro(err(500), 'status')).toContain('alterar o status');
    expect(mensagemDeErro(err(500), 'carregar')).toContain('carregar os dados');
  });
});
