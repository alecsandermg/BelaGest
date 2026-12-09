import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { SessionService } from '../services/session.service';
import { authInterceptor } from './auth.interceptor';

describe('authInterceptor', () => {
  const api = environment.apiUrl;
  let http: HttpClient;
  let controller: HttpTestingController;
  let session: SessionService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
  });

  afterEach(() => {
    controller.verify();
    vi.useRealTimers();
  });

  it('adds the Bearer header when a valid token exists and keeps other headers', () => {
    session.start('jwt', 1800);
    http.get(`${api}/api/clientes`, { headers: { 'X-Test': '1' } }).subscribe();

    const req = controller.expectOne(`${api}/api/clientes`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer jwt');
    expect(req.request.headers.get('X-Test')).toBe('1');
    req.flush({});
  });

  it('does not add the header without a token', () => {
    http.get(`${api}/api/clientes`).subscribe();

    const req = controller.expectOne(`${api}/api/clientes`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('does not add the header when the token is expired', () => {
    vi.useFakeTimers();
    session.start('jwt', 1800);
    vi.advanceTimersByTime(1801 * 1000);
    http.get(`${api}/api/clientes`).subscribe();

    const req = controller.expectOne(`${api}/api/clientes`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it.each(['/api/auth/login', '/api/usuarios'])('never sends the token on POST %s', (path) => {
    session.start('jwt', 1800);
    http.post(`${api}${path}`, {}).subscribe();

    const req = controller.expectOne(`${api}${path}`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('sends the token on non-POST requests to /api/usuarios', () => {
    session.start('jwt', 1800);
    http.get(`${api}/api/usuarios`).subscribe();

    const req = controller.expectOne(`${api}/api/usuarios`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer jwt');
    req.flush({});
  });

  it('does not send the token to other origins', () => {
    session.start('jwt', 1800);
    http.get('https://example.com/api/clientes').subscribe();

    const req = controller.expectOne('https://example.com/api/clientes');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('clears the session on 401', () => {
    session.start('jwt', 1800);
    http.get(`${api}/api/clientes`).subscribe({ error: () => undefined });

    controller.expectOne(`${api}/api/clientes`).flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(session.isValid()).toBe(false);
  });

  it.each([400, 403, 404, 500])('keeps the session on %i', (status) => {
    session.start('jwt', 1800);
    http.get(`${api}/api/clientes`).subscribe({ error: () => undefined });

    controller.expectOne(`${api}/api/clientes`).flush({}, { status, statusText: 'Error' });
    expect(session.isValid()).toBe(true);
  });
});
