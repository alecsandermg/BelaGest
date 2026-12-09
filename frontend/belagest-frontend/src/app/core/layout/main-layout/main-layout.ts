import { DOCUMENT } from '@angular/common';
import {
  afterNextRender,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  Injector,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  ActivatedRoute,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet,
} from '@angular/router';
import { filter } from 'rxjs';
import { SessionService } from '../../services/session.service';

interface NavItem {
  label: string;
  path: string;
}

// Keep in sync with $desktop in main-layout.scss
const DESKTOP_QUERY = '(min-width: 1024px)';

@Component({
  selector: 'app-main-layout',
  imports: [RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './main-layout.html',
  styleUrl: './main-layout.scss',
  host: { '(document:keydown)': 'onKeydown($event)' },
})
export class MainLayout {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);

  private readonly menuButton = viewChild.required<ElementRef<HTMLButtonElement>>('menuButton');
  private readonly sidebar = viewChild.required<ElementRef<HTMLElement>>('sidebar');
  private readonly content = viewChild.required<ElementRef<HTMLElement>>('content');

  protected readonly navItems: NavItem[] = [
    { label: 'Dashboard', path: '/dashboard' },
    { label: 'Clientes', path: '/clientes' },
    { label: 'Serviços', path: '/servicos' },
    { label: 'Agendamentos', path: '/agendamentos' },
    { label: 'Financeiro', path: '/financeiro' },
  ];

  protected readonly menuOpen = signal(false);
  // The activated route snapshot is not populated yet during construction; the
  // first NavigationEnd (fired after activation) fills it in.
  protected readonly pageTitle = signal('');

  constructor() {
    this.router.events
      .pipe(
        filter((event) => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => {
        this.pageTitle.set(this.currentTitle());
        this.closeMenu(true);
      });

    this.resetMenuOnDesktop();
  }

  protected toggleMenu(): void {
    if (this.menuOpen()) {
      this.closeMenu(true);
      return;
    }

    this.menuOpen.set(true);
    afterNextRender(() => this.drawerLinks()[0]?.focus(), { injector: this.injector });
  }

  /** Restoring focus waits for render: the page behind the drawer is inert until then. */
  protected closeMenu(restoreFocus = false): void {
    if (!this.menuOpen()) {
      return;
    }

    this.menuOpen.set(false);
    if (restoreFocus) {
      afterNextRender(() => this.menuButton().nativeElement.focus(), { injector: this.injector });
    }
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (!this.menuOpen()) {
      return;
    }

    if (event.key === 'Escape') {
      this.closeMenu(true);
    } else if (event.key === 'Tab') {
      this.trapFocus(event);
    }
  }

  /** A plain #anchor would resolve against <base href> and reload the app root. */
  protected skipToContent(event: Event): void {
    event.preventDefault();
    this.content().nativeElement.focus();
  }

  protected logout(): void {
    this.session.clear();
    this.router.navigate(['/login']);
  }

  private drawerLinks(): HTMLElement[] {
    return Array.from(this.sidebar().nativeElement.querySelectorAll<HTMLElement>('a[href]'));
  }

  // The rest of the page is inert while the drawer is open; this keeps Tab cycling
  // inside the drawer instead of leaving the document.
  private trapFocus(event: KeyboardEvent): void {
    const links = this.drawerLinks();
    const first = links[0];
    const last = links[links.length - 1];
    const active = this.injector.get(DOCUMENT).activeElement;
    const insideDrawer = this.sidebar().nativeElement.contains(active);

    if (!insideDrawer || (event.shiftKey && active === first)) {
      event.preventDefault();
      (event.shiftKey ? last : first).focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }

  /** Leaving the drawer open when crossing into desktop mode would keep the page inert. */
  private resetMenuOnDesktop(): void {
    const query = this.injector.get(DOCUMENT).defaultView?.matchMedia?.(DESKTOP_QUERY);
    if (!query) {
      return;
    }

    const onChange = (event: { matches: boolean }) => {
      if (event.matches) {
        this.menuOpen.set(false);
      }
    };

    query.addEventListener('change', onChange);
    this.injector.get(DestroyRef).onDestroy(() => query.removeEventListener('change', onChange));
  }

  private currentTitle(): string {
    let current = this.route;
    while (current.firstChild) {
      current = current.firstChild;
    }
    return current.snapshot.title ?? '';
  }
}
