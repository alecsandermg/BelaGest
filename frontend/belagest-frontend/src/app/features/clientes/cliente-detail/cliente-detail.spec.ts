import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { ClienteDetail } from './cliente-detail';

const URL = `${environment.apiUrl}/api/clientes/3`;

describe('ClienteDetail', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement!;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'clientes/:id', component: ClienteDetail }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/clientes/3');
  });

  afterEach(() => http.verify());

  it('shows all client information, navigation, edit action and the anamnesis history', () => {
    http.expectOne(URL).flush({
      id: 3,
      nome: 'Ana Souza',
      telefone: '11999990000',
      email: 'ana@x.com',
      dataNascimento: '1990-02-03',
      observacoes: 'Pele sensível',
      dataCriacao: '2026-01-01T10:00:00',
      dataAtualizacao: '2026-01-02T11:30:00',
    });
    harness.detectChanges();
    http.expectOne(`${URL}/anamneses`).flush([]);
    harness.detectChanges();

    const text = el().textContent;
    for (const expected of ['Ana Souza', '11999990000', 'ana@x.com', '03/02/1990', 'Pele sensível', '01/01/2026 10:00', '02/01/2026 11:30']) {
      expect(text).toContain(expected);
    }
    expect(el().querySelector('a[href="/clientes"]')).not.toBeNull();
    expect(el().querySelector('a[href="/clientes/3/editar"]')).not.toBeNull();
    expect(el().querySelector('#historico-anamneses')?.textContent).toContain('Histórico de anamneses');
  });

  it('shows fallbacks for missing optional fields', () => {
    http.expectOne(URL).flush({
      id: 3,
      nome: 'Ana',
      telefone: '1',
      email: null,
      dataNascimento: null,
      observacoes: null,
      dataCriacao: '2026-01-01T10:00:00',
      dataAtualizacao: '2026-01-01T10:00:00',
    });
    harness.detectChanges();
    http.expectOne(`${URL}/anamneses`).flush([]);

    expect(el().textContent).toContain('Não informado');
    expect(el().textContent).toContain('Não informada');
    expect(el().textContent).toContain('Nenhuma observação');
  });

  it('informs when the client is not found', () => {
    http.expectOne(URL).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();

    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Cliente não encontrada.');
  });

  it('retries after a server error', () => {
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    el().querySelector<HTMLButtonElement>('.state--error button')!.click();
    http.expectOne(URL).flush({ id: 3, nome: 'Ana', telefone: '1', dataCriacao: '2026-01-01T10:00:00', dataAtualizacao: '2026-01-01T10:00:00' });
    harness.detectChanges();
    http.expectOne(`${URL}/anamneses`).flush([]);

    expect(el().textContent).toContain('Ana');
  });
});
