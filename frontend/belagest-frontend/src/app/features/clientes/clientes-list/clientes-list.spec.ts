import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../../environments/environment';
import { Cliente } from '../cliente.model';
import { ClientesList } from './clientes-list';

const URL = `${environment.apiUrl}/api/clientes`;

const cliente = (id: number, nome: string, telefone: string, email: string | null = null): Cliente => ({
  id,
  nome,
  telefone,
  email,
  dataNascimento: null,
  observacoes: null,
  dataCriacao: '2026-01-01T10:00:00',
  dataAtualizacao: '2026-01-01T10:00:00',
});

describe('ClientesList', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  const open = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/clientes', ClientesList);
  };
  const el = () => harness.routeNativeElement!;
  const respond = (body: Cliente[]) => {
    http.expectOne(URL).flush(body);
    harness.detectChanges();
  };
  const click = (selector: string, index = 0) => {
    el().querySelectorAll<HTMLElement>(selector)[index].click();
    harness.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: 'clientes', component: ClientesList }]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shows title, subtitle, new button and a loading state', async () => {
    await open();

    expect(el().textContent).toContain('Clientes');
    expect(el().textContent).toContain('Gerencie suas clientes e informações.');
    expect(el().querySelector('a[href="/clientes/novo"]')?.textContent).toContain('Nova cliente');
    expect(el().textContent).toContain('Carregando');
    respond([]);
  });

  it('renders name, phone and email only when present', async () => {
    await open();
    respond([cliente(1, 'Ana', '1111', 'ana@x.com'), cliente(2, 'Bia', '2222')]);

    const items = el().querySelectorAll('.item');
    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('ana@x.com');
    expect(items[1].querySelectorAll('.item__meta').length).toBe(1);
  });

  it('shows the empty state', async () => {
    await open();
    respond([]);

    expect(el().textContent).toContain('Nenhuma cliente cadastrada');
  });

  it('shows an error and retries loading', async () => {
    await open();
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Server Error' });
    harness.detectChanges();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Não foi possível carregar');

    click('.state--error button');
    respond([cliente(1, 'Ana', '1')]);
    expect(el().querySelectorAll('.item').length).toBe(1);
  });

  it('filters by name (accent-insensitive) or phone', async () => {
    await open();
    respond([cliente(1, 'Maria José', '(11) 91234-5678'), cliente(2, 'Bia', '(21) 99999-0000')]);
    const input = el().querySelector<HTMLInputElement>('#busca')!;
    const search = (value: string) => {
      input.value = value;
      input.dispatchEvent(new Event('input'));
      harness.detectChanges();
    };

    search('jose');
    expect(el().querySelectorAll('.item').length).toBe(1);
    expect(el().textContent).toContain('Maria José');

    search('999990000');
    expect(el().textContent).toContain('Bia');
    expect(el().querySelectorAll('.item').length).toBe(1);

    search('zzz');
    expect(el().textContent).toContain('Nenhum resultado');
  });

  it('links to view and edit', async () => {
    await open();
    respond([cliente(5, 'Ana', '1')]);

    expect(el().querySelector('a[href="/clientes/5"]')).not.toBeNull();
    expect(el().querySelector('a[href="/clientes/5/editar"]')).not.toBeNull();
  });

  it('deletes after confirmation and removes the item', async () => {
    await open();
    respond([cliente(1, 'Ana', '1'), cliente(2, 'Bia', '2')]);

    click('.item__actions .btn--danger');
    expect(el().textContent).toContain('Excluir Ana?');
    click('.item__confirm .btn--danger');

    const req = http.expectOne(`${URL}/1`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
    harness.detectChanges();

    expect(el().querySelectorAll('.item').length).toBe(1);
    expect(el().textContent).not.toContain('Ana');
  });

  it('does not delete when cancelled', async () => {
    await open();
    respond([cliente(1, 'Ana', '1')]);

    click('.item__actions .btn--danger');
    click('.item__confirm .btn--secondary');

    http.expectNone(`${URL}/1`);
    expect(el().querySelectorAll('.item').length).toBe(1);
  });

  it('explains a 409 on delete and keeps the client', async () => {
    await open();
    respond([cliente(1, 'Ana', '1')]);

    click('.item__actions .btn--danger');
    click('.item__confirm .btn--danger');
    http.expectOne(`${URL}/1`).flush(null, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();

    expect(el().querySelector('.alert')?.textContent).toContain('anamnese');
    expect(el().querySelectorAll('.item').length).toBe(1);
  });

  it('reports 404 on delete and removes the stale item', async () => {
    await open();
    respond([cliente(1, 'Ana', '1')]);

    click('.item__actions .btn--danger');
    click('.item__confirm .btn--danger');
    http.expectOne(`${URL}/1`).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();

    expect(el().querySelector('.alert')?.textContent).toContain('não encontrada');
    expect(el().querySelectorAll('.item').length).toBe(0);
  });
});
