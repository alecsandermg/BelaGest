import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Dashboard } from './dashboard';

@Component({ template: '' })
class Stub {}

describe('Dashboard', () => {
  let router: Router;

  const open = async () => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard', Dashboard);
    return harness.routeNativeElement as HTMLElement;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'dashboard', component: Dashboard },
          { path: 'clientes', component: Stub },
          { path: 'agendamentos', component: Stub },
          { path: 'servicos', component: Stub },
        ]),
      ],
    });
    router = TestBed.inject(Router);
  });

  it('shows the welcome heading and subtitle', async () => {
    const root = await open();

    expect(root.querySelector('h2')!.textContent).toBe('Visão geral');
    expect(root.querySelector('.welcome__subtitle')!.textContent).toBe('Acompanhe seu negócio');
  });

  it('shows the four KPI cards with the unavailable placeholder, never a number', async () => {
    const root = await open();
    const cards = Array.from(root.querySelectorAll('.kpi'));

    expect(cards.map((c) => c.querySelector('dt')!.textContent!.trim())).toEqual([
      'Clientes',
      'Agendamentos',
      'Atendimentos',
      'Faturamento',
    ]);
    for (const card of cards) {
      const value = card.querySelector('dd')!;
      expect(value.querySelector('[aria-hidden="true"]')!.textContent).toBe('—');
      expect(value.textContent).toContain('Indisponível');
      expect(value.textContent).not.toMatch(/\d|R\$/);
    }
  });

  it('shows the empty state for upcoming appointments', async () => {
    const root = await open();
    const section = root.querySelector('[aria-labelledby="appointments-title"]')!;

    expect(section.querySelector('h3')!.textContent).toBe('Próximos agendamentos');
    expect(section.querySelector('svg[aria-hidden="true"]')).not.toBeNull();
    expect(section.querySelector('.empty__title')!.textContent).toBe('Nenhum agendamento por aqui');
    expect(section.querySelectorAll('li, tr').length).toBe(0);
  });

  it('exposes the quick actions as labelled links to their routes', async () => {
    const root = await open();
    const nav = root.querySelector('nav')!;
    const links = Array.from(nav.querySelectorAll('a'));

    expect(nav.getAttribute('aria-label')).toBe('Ações rápidas');
    expect(links.map((a) => [a.textContent!.trim(), a.getAttribute('href')])).toEqual([
      ['Nova cliente', '/clientes'],
      ['Agendar horário', '/agendamentos'],
      ['Novo atendimento', '/agendamentos'],
      ['Novo serviço', '/servicos'],
    ]);
  });

  it.each([
    ['Nova cliente', '/clientes'],
    ['Agendar horário', '/agendamentos'],
    ['Novo atendimento', '/agendamentos'],
    ['Novo serviço', '/servicos'],
  ])('navigates to the route for "%s"', async (label, url) => {
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/dashboard', Dashboard);
    const root = harness.routeNativeElement as HTMLElement;
    const link = Array.from(root.querySelectorAll('a')).find((a) => a.textContent!.trim() === label)!;

    link.click();
    await harness.fixture.whenStable();

    expect(router.url).toBe(url);
  });
});
