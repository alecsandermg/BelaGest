import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { environment } from '../../../environments/environment';
import { Login, maxUtf8Bytes, safeReturnUrl } from './login';

@Component({ template: '' })
class Stub {}

const LOGIN_URL = `${environment.apiUrl}/api/auth/login`;

describe('Login', () => {
  let router: Router;
  let http: HttpTestingController;

  const open = async (url = '/login') => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url, Login);
    return harness;
  };

  const fill = (root: HTMLElement, email: string, senha: string) => {
    for (const [id, value] of [['email', email], ['senha', senha]]) {
      const input = root.querySelector<HTMLInputElement>(`#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
  };

  const submit = (harness: RouterTestingHarness) => {
    harness.routeNativeElement!.querySelector('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  };

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Login },
          { path: 'dashboard', component: Stub },
          { path: 'clientes', component: Stub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    router = TestBed.inject(Router);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shows required and format errors without calling the API', async () => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'invalido', '');
    submit(harness);

    const text = harness.routeNativeElement!.textContent;
    expect(text).toContain('Informe um e-mail válido.');
    expect(text).toContain('Informe sua senha.');
    expect(harness.routeNativeElement!.querySelector('#email')!.getAttribute('aria-invalid')).toBe('true');
    http.expectNone(LOGIN_URL);
  });

  it('toggles password visibility', async () => {
    const harness = await open();
    const root = harness.routeNativeElement!;
    const input = root.querySelector<HTMLInputElement>('#senha')!;

    root.querySelector<HTMLButtonElement>('.login__toggle')!.click();
    harness.detectChanges();

    expect(input.type).toBe('text');
  });

  it('logs in and navigates to /dashboard by default', async () => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'a@b.com', 'segredo');
    submit(harness);

    const req = http.expectOne(LOGIN_URL);
    expect(req.request.body).toEqual({ email: 'a@b.com', senha: 'segredo' });
    req.flush({ accessToken: 'jwt', tokenType: 'Bearer', expiresIn: 1800 });
    await harness.fixture.whenStable();

    expect(router.url).toBe('/dashboard');
  });

  it('navigates to a safe returnUrl after login', async () => {
    const harness = await open('/login?returnUrl=%2Fclientes');
    fill(harness.routeNativeElement!, 'a@b.com', 'segredo');
    submit(harness);

    http.expectOne(LOGIN_URL).flush({ accessToken: 'jwt', tokenType: 'Bearer', expiresIn: 1800 });
    await harness.fixture.whenStable();

    expect(router.url).toBe('/clientes');
  });

  it.each([
    ['400', 400, 'Verifique os dados informados e tente novamente.'],
    ['401', 401, 'E-mail ou senha inválidos.'],
    ['500', 500, 'Login temporariamente indisponível. Tente novamente em instantes.'],
    ['network error', 0, 'Login temporariamente indisponível. Tente novamente em instantes.'],
  ])('shows the right message on %s', async (_name, status, message) => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'a@b.com', 'segredo');
    submit(harness);

    const req = http.expectOne(LOGIN_URL);
    if (status === 0) {
      req.error(new ProgressEvent('error'));
    } else {
      req.flush({}, { status, statusText: 'Error' });
    }
    harness.detectChanges();

    expect(harness.routeNativeElement!.querySelector('[role="alert"]')?.textContent).toContain(message);
    expect(router.url).toBe('/login');
  });

  it('rejects passwords over 72 UTF-8 bytes without calling the API', async () => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'a@b.com', 'a'.repeat(73));
    submit(harness);

    expect(harness.routeNativeElement!.textContent).toContain('no máximo 72 bytes');
    http.expectNone(LOGIN_URL);
  });

  it('counts multibyte characters by bytes, not string length', async () => {
    const harness = await open();
    // 37 x "é" = 37 characters but 74 bytes
    fill(harness.routeNativeElement!, 'a@b.com', 'é'.repeat(37));
    submit(harness);

    expect(harness.routeNativeElement!.textContent).toContain('no máximo 72 bytes');
    http.expectNone(LOGIN_URL);
  });

  it('accepts a password of exactly 72 bytes', async () => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'a@b.com', 'é'.repeat(36));
    submit(harness);

    http.expectOne(LOGIN_URL).flush({}, { status: 500, statusText: 'Error' });
  });

  it('prevents multiple submissions while loading', async () => {
    const harness = await open();
    fill(harness.routeNativeElement!, 'a@b.com', 'segredo');
    submit(harness);
    submit(harness);

    const requests = http.match(LOGIN_URL);
    expect(requests.length).toBe(1);
    expect(harness.routeNativeElement!.querySelector<HTMLButtonElement>('[type="submit"]')!.disabled).toBe(true);
    requests[0].flush({}, { status: 500, statusText: 'Error' });
  });
});

describe('maxUtf8Bytes', () => {
  const validate = (value: string) => maxUtf8Bytes(72)(new FormControl(value));

  it.each([
    ['72 ASCII characters', 'a'.repeat(72)],
    ['36 two-byte characters (72 bytes)', 'é'.repeat(36)],
    ['18 four-byte emojis (72 bytes)', '😀'.repeat(18)],
    ['71 ASCII + 1 two-byte would be 73, so 70 + é', 'a'.repeat(70) + 'é'],
  ])('accepts %s', (_name, value) => {
    expect(validate(value)).toBeNull();
  });

  it.each([
    ['73 ASCII characters', 'a'.repeat(73)],
    ['37 two-byte characters (74 bytes)', 'é'.repeat(37)],
    ['19 emojis (76 bytes, only 38 string characters)', '😀'.repeat(19)],
    ['71 ASCII + 1 two-byte (73 bytes)', 'a'.repeat(71) + 'é'],
  ])('rejects %s', (_name, value) => {
    expect(validate(value)).toEqual({ maxUtf8Bytes: { max: 72, actual: expect.any(Number) } });
  });
});

describe('safeReturnUrl', () => {
  it.each(['/clientes', '/clientes/5?aba=anamnese'])('accepts %s', (url) => {
    expect(safeReturnUrl(url)).toBe(url);
  });

  it.each([null, '', 'clientes', '//evil.com', '/\\evil.com', 'https://evil.com', 'javascript:alert(1)', '/a\\b'])(
    'rejects %s',
    (url) => {
      expect(safeReturnUrl(url)).toBe('/dashboard');
    },
  );
});
