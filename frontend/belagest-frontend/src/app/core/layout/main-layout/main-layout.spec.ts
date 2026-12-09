import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { SessionService } from '../../services/session.service';
import { MainLayout } from './main-layout';

@Component({ template: '<p>conteudo</p>' })
class Stub {}

describe('MainLayout', () => {
  let router: Router;
  let session: SessionService;

  // Controllable stand-in for window.matchMedia (jsdom does not implement it)
  const media = {
    listeners: [] as ((event: { matches: boolean }) => void)[],
    change(matches: boolean) {
      this.listeners.slice().forEach((listener) => listener({ matches }));
    },
  };

  const open = async (url = '/dashboard') => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    // jsdom applies the desktop media-query rule (display:none) and refuses to focus hidden elements
    const button = (harness.routeNativeElement as HTMLElement).querySelector<HTMLElement>('.header__menu');
    button!.style.display = 'inline-flex';
    return harness;
  };

  const settle = async (harness: RouterTestingHarness) => {
    await harness.fixture.whenStable();
    harness.detectChanges();
  };

  const el = (harness: RouterTestingHarness) => harness.routeNativeElement as HTMLElement;
  const menuButton = (root: HTMLElement) => root.querySelector<HTMLButtonElement>('.header__menu')!;
  const links = (root: HTMLElement) =>
    Array.from(root.querySelectorAll<HTMLAnchorElement>('.sidebar a[href]'));

  const openDrawer = async (harness: RouterTestingHarness) => {
    menuButton(el(harness)).click();
    await settle(harness);
  };

  const openWithDrawer = async () => {
    const harness = await open();
    await openDrawer(harness);
    return harness;
  };

  const press = (key: string, shiftKey = false) => {
    const event = new KeyboardEvent('keydown', { key, shiftKey, bubbles: true, cancelable: true });
    document.dispatchEvent(event);
    return event;
  };

  beforeEach(() => {
    media.listeners = [];
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: () => ({
        matches: false,
        addEventListener: (_: string, listener: never) => media.listeners.push(listener),
        removeEventListener: (_: string, listener: never) => {
          media.listeners = media.listeners.filter((l) => l !== listener);
        },
      }),
    });
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Stub },
          {
            path: '',
            component: MainLayout,
            children: [
              { path: 'dashboard', title: 'Dashboard', component: Stub },
              { path: 'clientes', title: 'Clientes', component: Stub },
            ],
          },
        ]),
      ],
    });
    router = TestBed.inject(Router);
    session = TestBed.inject(SessionService);
    session.start('jwt', 1800);
  });

  it('renders the main navigation with the five modules', async () => {
    const root = el(await open());
    const nav = root.querySelector('nav')!;
    const links = Array.from(nav.querySelectorAll('a'));

    expect(nav.getAttribute('aria-label')).toBe('Navegação principal');
    expect(links.map((a) => a.textContent!.trim())).toEqual([
      'Dashboard',
      'Clientes',
      'Serviços',
      'Agendamentos',
      'Financeiro',
    ]);
    expect(links.map((a) => a.getAttribute('href'))).toEqual([
      '/dashboard',
      '/clientes',
      '/servicos',
      '/agendamentos',
      '/financeiro',
    ]);
    expect(root.querySelector('main')).not.toBeNull();
  });

  it('marks the current page link and shows its title in the header', async () => {
    const harness = await open('/clientes');
    const root = el(harness);

    expect(root.querySelector('h1')!.textContent).toBe('Clientes');
    const current = root.querySelectorAll('a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent!.trim()).toBe('Clientes');

    await harness.navigateByUrl('/dashboard');
    expect(root.querySelector('h1')!.textContent).toBe('Dashboard');
  });

  it('logs out: clears the session and redirects to /login', async () => {
    const harness = await open();
    el(harness).querySelector<HTMLButtonElement>('.btn')!.click();
    await harness.fixture.whenStable();

    expect(session.isValid()).toBe(false);
    expect(sessionStorage.length).toBe(0);
    expect(router.url).toBe('/login');
  });

  it('toggles the mobile menu with aria-expanded and closes it with Escape, restoring focus', async () => {
    const harness = await open();
    const root = el(harness);
    const sidebar = root.querySelector('#sidebar')!;

    expect(menuButton(root).getAttribute('aria-expanded')).toBe('false');

    await openDrawer(harness);
    expect(menuButton(root).getAttribute('aria-expanded')).toBe('true');
    expect(sidebar.classList).toContain('sidebar--open');
    expect(document.activeElement).toBe(links(root)[0]);

    press('Escape');
    await settle(harness);
    expect(menuButton(root).getAttribute('aria-expanded')).toBe('false');
    expect(sidebar.classList).not.toContain('sidebar--open');
    expect(document.activeElement).toBe(menuButton(root));
  });

  it('closes the menu after navigating and restores focus to the menu button', async () => {
    const harness = await open();
    const root = el(harness);

    await openDrawer(harness);
    links(root)[1].click();
    await settle(harness);

    expect(router.url).toBe('/clientes');
    expect(menuButton(root).getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(menuButton(root));
  });

  it('closes the menu from the backdrop and restores focus to the menu button', async () => {
    const harness = await open();
    const root = el(harness);

    await openDrawer(harness);
    root.querySelector<HTMLElement>('.layout__backdrop')!.click();
    await settle(harness);

    expect(menuButton(root).getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(menuButton(root));
  });

  describe('focus containment while the drawer is open', () => {
    it('makes the page behind the drawer inert only while open', async () => {
      const harness = await open();
      const root = el(harness);
      const behind = () => [root.querySelector('.layout__body'), root.querySelector('.skip-link')];

      expect(behind().every((node) => !node!.hasAttribute('inert'))).toBe(true);

      await openDrawer(harness);
      expect(behind().every((node) => node!.hasAttribute('inert'))).toBe(true);

      press('Escape');
      await settle(harness);
      expect(behind().every((node) => !node!.hasAttribute('inert'))).toBe(true);
    });

    it('wraps Tab from the last link to the first', async () => {
      const root = el(await openWithDrawer());
      const items = links(root);

      items[items.length - 1].focus();
      const event = press('Tab');

      expect(event.defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(items[0]);
    });

    it('wraps Shift+Tab from the first link to the last', async () => {
      const root = el(await openWithDrawer());
      const items = links(root);

      items[0].focus();
      const event = press('Tab', true);

      expect(event.defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(items[items.length - 1]);
    });

    it('pulls focus back into the drawer if it was outside, and leaves inner Tab moves alone', async () => {
      const root = el(await openWithDrawer());
      const items = links(root);

      (document.activeElement as HTMLElement).blur();
      press('Tab');
      expect(document.activeElement).toBe(items[0]);

      expect(press('Tab').defaultPrevented).toBe(false);
    });

    it('does not interfere with Tab when the drawer is closed', async () => {
      const harness = await open();
      links(el(harness))[0].focus();

      expect(press('Tab', true).defaultPrevented).toBe(false);
    });
  });

  describe('crossing the 1024px breakpoint', () => {
    it('resets the open drawer when entering desktop mode', async () => {
      const harness = await open();
      const root = el(harness);

      await openDrawer(harness);
      media.change(true);
      harness.detectChanges();

      const sidebar = root.querySelector('#sidebar')!;
      expect(menuButton(root).getAttribute('aria-expanded')).toBe('false');
      expect(sidebar.classList).not.toContain('sidebar--open');
      expect(root.querySelector('.layout__body')!.hasAttribute('inert')).toBe(false);
      expect(root.querySelector('.layout__backdrop')).toBeNull();
    });

    it('keeps an open drawer when the viewport leaves desktop mode', async () => {
      const harness = await open();
      const root = el(harness);

      await openDrawer(harness);
      media.change(false);
      harness.detectChanges();

      expect(menuButton(root).getAttribute('aria-expanded')).toBe('true');
    });

    it('stops listening once the layout is destroyed', async () => {
      const harness = await open();
      expect(media.listeners.length).toBe(1);

      harness.fixture.destroy();
      expect(media.listeners.length).toBe(0);
    });
  });
});
