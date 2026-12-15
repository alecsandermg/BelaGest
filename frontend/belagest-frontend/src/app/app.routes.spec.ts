import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from './app.routes';
import { SessionService } from './core/services/session.service';

describe('app routes', () => {
  let router: Router;
  let session: SessionService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()] });
    router = TestBed.inject(Router);
    session = TestBed.inject(SessionService);
  });

  it('keeps /login public', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/login');

    expect(router.url).toBe('/login');
    expect(harness.routeNativeElement?.textContent).toContain('Acesse sua conta');
  });

  it('redirects unauthenticated access to /dashboard to /login with returnUrl', async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard');

    expect(router.url).toBe('/login?returnUrl=%2Fdashboard');
  });

  it('allows /dashboard with a valid session', async () => {
    session.start('jwt', 1800);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard');

    expect(router.url).toBe('/dashboard');
    expect(harness.routeNativeElement?.textContent).toContain('Dashboard');
  });

  it.each(['/clientes', '/clientes/novo', '/clientes/1', '/clientes/1/editar', '/servicos', '/servicos/novo', '/servicos/1', '/servicos/1/editar', '/agendamentos', '/agendamentos/novo', '/agendamentos/1/editar'])(
    'protects %s with the auth guard',
    async (url) => {
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);

      expect(router.url).toBe(`/login?returnUrl=${encodeURIComponent(url)}`);
    },
  );

  it.each(['/financeiro'])(
    'protects %s and shows the placeholder inside the layout when authenticated',
    async (url) => {
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);
      expect(router.url).toBe(`/login?returnUrl=${encodeURIComponent(url)}`);

      session.start('jwt', 1800);
      await harness.navigateByUrl(url);
      const text = harness.routeNativeElement?.textContent;

      expect(router.url).toBe(url);
      expect(text).toContain('Em desenvolvimento');
      expect(harness.routeNativeElement?.querySelector('nav')).not.toBeNull();
    },
  );

  it.each(['/agendamentos', '/agendamentos/novo', '/agendamentos/1/editar'])(
    'shows %s inside the authenticated layout',
    async (url) => {
      session.start('jwt', 1800);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);
      expect(router.url).toBe(url);
      expect(harness.routeNativeElement?.querySelector('nav')).not.toBeNull();
      const http = TestBed.inject(HttpTestingController);
      const pendentes = http.match(() => true);
      expect(pendentes.length).toBeGreaterThan(0);
      expect(pendentes.every((req) => req.request.url.includes('/api/'))).toBe(true);
      pendentes.forEach((req) => {
        if (!req.cancelled) req.flush(null, { status: 500, statusText: 'Error' });
      });
    },
  );

  it.each(['/servicos', '/servicos/novo', '/servicos/1', '/servicos/1/editar'])(
    'shows %s inside the authenticated layout',
    async (url) => {
      session.start('jwt', 1800);
      const harness = await RouterTestingHarness.create();
      await harness.navigateByUrl(url);
      expect(router.url).toBe(url);
      expect(harness.routeNativeElement?.querySelector('nav')).not.toBeNull();
      const http = TestBed.inject(HttpTestingController);
      if (url !== '/servicos/novo') {
        const request = http.expectOne((req) => req.url.endsWith(url === '/servicos' ? '/api/servicos' : '/api/servicos/1'));
        request.flush(url === '/servicos' ? [] : { id: 1, nome: 'Corte', descricao: null, preco: 10, duracaoMinutos: 30, ativo: true, dataCriacao: '2026-01-01T10:00:00', dataAtualizacao: '2026-01-01T10:00:00' });
      }
      http.verify();
    },
  );

  it('re-checks the session when navigating between pages inside the layout', async () => {
    session.start('jwt', 1800);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard');

    session.clear();
    await harness.navigateByUrl('/clientes');

    expect(router.url).toBe('/login?returnUrl=%2Fclientes');
  });

  it.each(['/', '/rota-inexistente'])('redirects %s to /dashboard', async (url) => {
    session.start('jwt', 1800);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);

    expect(router.url).toBe('/dashboard');
  });
});
