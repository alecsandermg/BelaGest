import { provideHttpClient } from '@angular/common/http';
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
    TestBed.configureTestingModule({ providers: [provideRouter(routes), provideHttpClient()] });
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

  it.each(['/clientes', '/servicos', '/agendamentos', '/financeiro'])(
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
