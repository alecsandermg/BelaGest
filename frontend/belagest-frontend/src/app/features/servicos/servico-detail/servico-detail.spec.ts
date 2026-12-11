import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { ServicoDetail } from './servico-detail';

const URL = `${environment.apiUrl}/api/servicos/3`;

describe('ServicoDetail', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement!;
  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'servicos/:id', component: ServicoDetail }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/servicos/3');
  });
  afterEach(() => http.verify());

  it('shows all fields and edit navigation', () => {
    http.expectOne(URL).flush({
      id: 3,
      nome: 'Corte',
      descricao: 'Cabelo',
      preco: 25.5,
      duracaoMinutos: 30,
      ativo: false,
      dataCriacao: '2026-01-01T10:00:00',
      dataAtualizacao: '2026-01-02T11:30:00',
    });
    harness.detectChanges();
    for (const text of [
      'Corte',
      'Cabelo',
      '25,50',
      '30 minutos',
      'Inativo',
      '01/01/2026 10:00',
      '02/01/2026 11:30',
    ]) {
      expect(el().textContent).toContain(text);
    }
    expect(el().querySelector('a[href="/servicos/3/editar"]')).not.toBeNull();
    expect(el().querySelector('a[href="/servicos"]')).not.toBeNull();
  });

  it('reports an error and retries', () => {
    http.expectOne(URL).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço não encontrado');
    el().querySelector<HTMLButtonElement>('.state--error button')!.click();
    http
      .expectOne(URL)
      .flush({
        id: 3,
        nome: 'Corte',
        descricao: null,
        preco: 1,
        duracaoMinutos: 1,
        ativo: true,
        dataCriacao: '2026-01-01T10:00:00',
        dataAtualizacao: '2026-01-01T10:00:00',
      });
    harness.detectChanges();
    expect(el().textContent).toContain('Sem descrição');
  });
});
