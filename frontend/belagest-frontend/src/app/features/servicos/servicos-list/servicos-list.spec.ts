import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { ServicosList } from './servicos-list';

const URL = `${environment.apiUrl}/api/servicos`;
const servico = {
  id: 1,
  nome: 'Corte',
  descricao: 'Cabelo',
  preco: 25.5,
  duracaoMinutos: 30,
  ativo: true,
  dataCriacao: '2026-01-01T10:00:00',
  dataAtualizacao: '2026-01-01T10:00:00',
};

describe('ServicosList', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement!;
  const click = (selector: string) => {
    el().querySelector<HTMLElement>(selector)!.click();
    harness.detectChanges();
  };
  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'servicos', component: ServicosList }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/servicos');
  });
  afterEach(() => http.verify());

  it('shows loading, service information and navigation', () => {
    expect(el().textContent).toContain('Carregando serviços');
    http.expectOne(URL).flush([servico]);
    harness.detectChanges();
    for (const text of ['Corte', 'Cabelo', '25,50', '30 min', 'Ativo'])
      expect(el().textContent).toContain(text);
    expect(el().querySelector('a[href="/servicos/1"]')).not.toBeNull();
    expect(el().querySelector('a[href="/servicos/1/editar"]')).not.toBeNull();
  });

  it('loads all when requested and reacts to filter changes', () => {
    const initial = http.expectOne(URL);
    const checkbox = el().querySelector<HTMLInputElement>('input[type=checkbox]')!;
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));
    expect(initial.cancelled).toBe(true);
    http.expectOne(`${URL}?incluirInativos=true`).flush([{ ...servico, ativo: false }]);
    harness.detectChanges();
    expect(el().textContent).toContain('Inativo');
    checkbox.checked = false;
    checkbox.dispatchEvent(new Event('change'));
    http.expectOne(URL).flush([]);
    harness.detectChanges();
    expect(el().textContent).toContain('Nenhum serviço encontrado');
  });

  it('confirms deactivation, removes active services and reactivates inactive ones', () => {
    http.expectOne(URL).flush([servico]);
    harness.detectChanges();
    click('.item__actions button');
    expect(el().textContent).toContain('Desativar Corte?');
    click('.item__confirm .btn--secondary');
    http.expectNone(`${URL}/1`);
    click('.item__actions button');
    click('.item__confirm .btn--primary');
    const del = http.expectOne(`${URL}/1`);
    expect(del.request.method).toBe('DELETE');
    del.flush(null);
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço desativado com sucesso.');
    expect(el().querySelector('.item')).toBeNull();
    const checkbox = el().querySelector<HTMLInputElement>('input[type=checkbox]')!;
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));
    http.expectOne(`${URL}?incluirInativos=true`).flush([{ ...servico, ativo: false }]);
    harness.detectChanges();
    click('.item__actions button');
    click('.item__confirm .btn--primary');
    const patch = http.expectOne(`${URL}/1/ativacao`);
    expect(patch.request.body).toEqual({ ativo: true });
    patch.flush(servico);
    harness.detectChanges();
    expect(el().textContent).toContain('Serviço reativado com sucesso.');
    expect(el().textContent).toContain('Status: Ativo');
  });

  it('shows load and activation errors without hiding the service', () => {
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().textContent).toContain('Não foi possível carregar');
    click('.state--error button');
    http.expectOne(URL).flush([servico]);
    harness.detectChanges();
    click('.item__actions button');
    click('.item__confirm .btn--primary');
    http.expectOne(`${URL}/1`).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();
    expect(el().textContent).toContain('Não foi possível alterar');
    expect(el().textContent).toContain('Corte');
  });
});
