import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';
import { SessionService } from './session.service';

describe('AuthService / SessionService', () => {
  let auth: AuthService;
  let session: SessionService;
  let http: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    auth = TestBed.inject(AuthService);
    session = TestBed.inject(SessionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  it('posts credentials to the login endpoint and starts the session', () => {
    auth.login({ email: 'a@b.com', senha: 'x' }).subscribe();

    const req = http.expectOne(`${environment.apiUrl}/api/auth/login`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ email: 'a@b.com', senha: 'x' });
    req.flush({ accessToken: 'jwt', tokenType: 'Bearer', expiresIn: 1800 });

    expect(session.isValid()).toBe(true);
    expect(session.getToken()).toBe('jwt');
  });

  it('expires the session based on expiresIn', () => {
    vi.useFakeTimers();
    session.start('jwt', 1800);

    vi.advanceTimersByTime(1799 * 1000);
    expect(session.isValid()).toBe(true);

    vi.advanceTimersByTime(2 * 1000);
    expect(session.isValid()).toBe(false);
    expect(session.getToken()).toBeNull();
    expect(sessionStorage.length).toBe(0);
  });

  it('clears the session', () => {
    session.start('jwt', 1800);
    session.clear();

    expect(session.getToken()).toBeNull();
    expect(session.isValid()).toBe(false);
  });
});
