import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { SessionService } from '../services/session.service';
import { authGuard } from './auth.guard';

describe('authGuard', () => {
  let session: SessionService;
  let router: Router;

  const run = (url: string) =>
    TestBed.runInInjectionContext(() =>
      authGuard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    );

  beforeEach(() => {
    sessionStorage.clear();
    session = TestBed.inject(SessionService);
    router = TestBed.inject(Router);
  });

  afterEach(() => vi.useRealTimers());

  it('allows navigation with a valid session', () => {
    session.start('jwt', 1800);
    expect(run('/clientes')).toBe(true);
  });

  it('redirects to /login when there is no token', () => {
    const result = run('/clientes') as UrlTree;
    expect(router.serializeUrl(result)).toBe('/login?returnUrl=%2Fclientes');
  });

  it('redirects to /login when the token is expired', () => {
    vi.useFakeTimers();
    session.start('jwt', 1800);
    vi.advanceTimersByTime(1801 * 1000);

    const result = run('/clientes') as UrlTree;
    expect(result.toString()).toContain('/login');
  });

  it('preserves the requested URL, including its query string, in returnUrl', () => {
    const result = run('/clientes/5?aba=anamnese') as UrlTree;
    expect(result.queryParams['returnUrl']).toBe('/clientes/5?aba=anamnese');
  });
});
