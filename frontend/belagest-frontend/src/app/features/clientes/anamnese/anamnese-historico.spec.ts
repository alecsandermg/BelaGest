import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { AnamneseHistorico } from './anamnese-historico';

const URL = `${environment.apiUrl}/api/clientes/3/anamneses`;

const resumo = (versao: number) => ({
  id: versao * 10,
  versao,
  dataEnvio: '2026-12-01T10:30:00',
  dataConfirmacao: '2026-12-01T10:30:00',
  versaoAvisoPrivacidade: '2026-01',
});

// Sample data in the shape of the API contract, not a question catalogue
const detalhe = (versao: number) => ({
  ...resumo(versao),
  clienteId: 3,
  dataCriacao: '2026-12-01T10:30:00',
  declaracaoVeracidade: true,
  respostas: [
    { codigoPergunta: 'ALERGIA', pergunta: 'Possui alergia?', resposta: 'Sim', detalhes: 'Látex' },
    { codigoPergunta: 'GESTANTE', pergunta: 'Gestante?', resposta: 'Não', detalhes: null },
  ],
});

describe('AnamneseHistorico', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<AnamneseHistorico>;

  const el = () => fixture.nativeElement as HTMLElement;
  const versoes = () => Array.from(el().querySelectorAll<HTMLButtonElement>('.version__toggle'));
  const click = (botao: Element) => {
    (botao as HTMLButtonElement).click();
    fixture.detectChanges();
  };
  const listar = (versions: number[]) => {
    http.expectOne(URL).flush(versions.map(resumo));
    fixture.detectChanges();
  };
  const responder = (versao: number) => {
    http.expectOne(`${URL}/${versao}`).flush(detalhe(versao));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AnamneseHistorico);
    fixture.componentRef.setInput('clienteId', 3);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('lists versions in the order of the API, without loading any answers', () => {
    expect(el().textContent).toContain('Carregando anamneses');
    listar([2, 1]);

    expect(versoes().map((v) => v.querySelector('.version__title')!.textContent)).toEqual([
      'Versão 2',
      'Versão 1',
    ]);
    expect(el().textContent).toContain('Confirmada em 01/12/2026 10:30');
    expect(el().textContent).not.toContain('Possui alergia?');
  });

  it('shows the empty history', () => {
    listar([]);

    expect(el().textContent).toContain('Nenhuma anamnese registrada');
  });

  it('opens a version read-only, and removes the answers when closed', () => {
    listar([2, 1]);
    click(versoes()[1]);
    expect(el().textContent).toContain('Carregando versão 1');
    responder(1);

    for (const texto of ['Possui alergia?', 'Sim', 'Detalhes: Látex', 'Gestante?', '2026-01']) {
      expect(el().textContent).toContain(texto);
    }
    expect(versoes()[1].getAttribute('aria-expanded')).toBe('true');
    expect(el().querySelector('input, textarea, select, form')).toBeNull();
    expect(el().textContent).not.toMatch(/Editar|Excluir/);

    click(versoes()[1]);
    expect(el().textContent).not.toContain('Possui alergia?');
  });

  it('ignores a slow response after another version is chosen', () => {
    listar([2, 1]);
    click(versoes()[0]);
    const lenta = http.expectOne(`${URL}/2`);
    click(versoes()[1]);

    expect(lenta.cancelled).toBe(true);
    responder(1);
    expect(el().querySelector('#anamnese-1')).not.toBeNull();
  });

  it.each([
    [403, 'não tem permissão'],
    [500, 'Não foi possível carregar'],
    [0, 'conectar ao servidor'],
  ])('explains a %s on the history and retries', (status, mensagem) => {
    http.expectOne(URL).flush(null, { status, statusText: 'Error' });
    fixture.detectChanges();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain(mensagem);

    click(el().querySelector('.failure button')!);
    listar([1]);
    expect(versoes().length).toBe(1);
  });

  it('explains a failure opening a version and retries', () => {
    listar([1]);
    click(versoes()[0]);
    http.expectOne(`${URL}/1`).flush(null, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain('Anamnese não encontrada.');

    click(el().querySelector('.failure button')!);
    responder(1);
    expect(el().textContent).toContain('Possui alergia?');
  });

  it('sends the user to the login page when the session expired', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    http.expectOne(URL).flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(navigate).toHaveBeenCalledWith(['/login'], expect.anything());
  });
});
