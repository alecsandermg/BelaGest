import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { Lancamento } from '../financeiro.model';
import { HistoricoLancamento } from '../lancamento.model';
import { descreverEvento } from './historico-eventos';
import { LancamentoDetail } from './lancamento-detail';

@Component({ template: '' })
class Stub {}

const URL = `${environment.apiUrl}/api/lancamentos/5`;
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

const lancamento = (extra: Partial<Lancamento> = {}): Lancamento => ({
  id: 5,
  tipo: 'RECEITA',
  status: 'PENDENTE',
  categoriaId: 1,
  categoriaNome: 'Serviços',
  agendamentoId: 12,
  clienteId: 7,
  clienteNome: 'Carla',
  descricao: 'Atendimento',
  valor: 120,
  dataVencimento: '2026-12-20',
  dataPagamento: null,
  formaPagamento: null,
  motivoCancelamento: null,
  dataCancelamento: null,
  observacoes: 'Pago em duas vezes',
  dataCriacao: '2026-12-01T10:00:00-03:00',
  dataAtualizacao: '2026-12-01T10:00:00-03:00',
  origemId: null,
  corrigeId: null,
  despesaRecorrenteId: null,
  competencia: null,
  ...extra,
});

const evento = (extra: Partial<HistoricoLancamento>): HistoricoLancamento => ({
  id: 1,
  tipoEvento: 'CRIACAO',
  statusAnterior: null,
  statusNovo: 'PENDENTE',
  alteracoes: null,
  motivo: null,
  origem: 'USUARIO',
  dataAlteracao: '2026-12-01T10:30:00-03:00',
  ...extra,
});

const quando = (i: string) => `<${i}>`;

describe('descreverEvento', () => {
  it('describes creation, including automatic generation and creation already paid', () => {
    expect(descreverEvento(evento({}), quando).titulo).toBe('Lançamento criado');
    expect(descreverEvento(evento({ statusNovo: 'PAGO' }), quando).titulo).toBe('Lançamento criado já como pago');
    expect(descreverEvento(evento({ origem: 'GERACAO_RECORRENCIA' }), quando).titulo).toBe(
      'Gerado automaticamente pela despesa recorrente',
    );
  });

  it('describes payment and cancellation transitions with the reason', () => {
    expect(
      descreverEvento(evento({ tipoEvento: 'TRANSICAO_STATUS', statusAnterior: 'PENDENTE', statusNovo: 'PAGO' }), quando).titulo,
    ).toBe('Pagamento registrado');
    const cancelado = descreverEvento(
      evento({ tipoEvento: 'TRANSICAO_STATUS', statusAnterior: 'PENDENTE', statusNovo: 'CANCELADO', motivo: 'desistiu' }),
      quando,
    );
    expect(cancelado.titulo).toBe('Lançamento cancelado');
    expect(cancelado.motivo).toBe('desistiu');
    expect(
      descreverEvento(
        evento({ tipoEvento: 'TRANSICAO_STATUS', statusAnterior: 'PENDENTE', statusNovo: 'CANCELADO', origem: 'CANCELAMENTO_AGENDAMENTO' }),
        quando,
      ).titulo,
    ).toBe('Cancelado junto com o agendamento');
  });

  it('describes edits from the backend {de, para} changes, hiding internal identifiers', () => {
    const e = descreverEvento(
      evento({
        tipoEvento: 'EDICAO',
        statusAnterior: 'PENDENTE',
        alteracoes: {
          descricao: { de: 'Antes', para: 'Depois' },
          valor: { de: '100.00', para: '150.5' },
          dataVencimento: { de: '2026-12-20', para: null },
          categoriaId: { de: 1, para: 2 },
          clienteId: { de: null, para: 7 },
          observacoes: { de: null, para: 'x' },
          campoInterno: { de: 'a', para: 'b' },
        },
      }),
      quando,
    );
    expect(e.titulo).toBe('Lançamento editado');
    expect(e.detalhes.map(normalizar)).toEqual([
      'Descrição: “Antes” → “Depois”',
      'Valor: R$ 100,00 → R$ 150,50',
      'Vencimento: 20/12/2026 → sem data',
      'Categoria alterada',
      'Cliente alterado',
      'Observações alteradas',
    ]);
    expect(e.detalhes.join(' ')).not.toMatch(/\b7\b|\b2\b/);
    expect(e.quando).toBe('<2026-12-01T10:30:00-03:00>');
  });

  it('falls back to neutral text for unknown events and statuses', () => {
    expect(descreverEvento(evento({ tipoEvento: 'OUTRO' }), quando).titulo).toBe('Evento registrado');
    expect(
      descreverEvento(evento({ tipoEvento: 'TRANSICAO_STATUS', statusAnterior: 'PAGO', statusNovo: 'PENDENTE' }), quando).titulo,
    ).toBe('Status alterado de Pago para Pendente');
  });
});

describe('LancamentoDetail', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const el = () => harness.routeNativeElement as HTMLElement;

  const abrir = async () => {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/financeiro/lancamentos/5', LancamentoDetail);
  };
  const responder = (l: Lancamento, historico: HistoricoLancamento[]) => {
    http.expectOne(URL).flush(l);
    http.expectOne(`${URL}/historico`).flush(historico);
    harness.detectChanges();
  };
  const meta = () =>
    Object.fromEntries(
      Array.from(el().querySelectorAll('.dados > div')).map((d) => [
        normalizar(d.querySelector('dt')!.textContent),
        normalizar(d.querySelector('dd')!.textContent),
      ]),
    );

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-10T15:00:00Z'));
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'financeiro/lancamentos/:id', component: LancamentoDetail },
          { path: 'financeiro/lancamentos', component: Stub },
          { path: 'login', component: Stub },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  it('shows the details and the formatted history, with an edit link for pending entries', async () => {
    await abrir();
    expect(el().textContent).toContain('Carregando lançamento');
    responder(lancamento(), [
      evento({ id: 1 }),
      evento({
        id: 2,
        tipoEvento: 'EDICAO',
        statusAnterior: 'PENDENTE',
        alteracoes: { valor: { de: '100.00', para: '120.00' } },
        dataAlteracao: '2026-12-02T09:00:00-03:00',
      }),
    ]);

    expect(el().querySelector('h2')!.textContent).toBe('Atendimento');
    expect(meta()).toMatchObject({
      Valor: 'R$ 120,00',
      Categoria: 'Serviços',
      Cliente: 'Carla',
      Agendamento: 'Nº 12',
      Vencimento: '20/12/2026',
      Observações: 'Pago em duas vezes',
    });
    const eventos = Array.from(el().querySelectorAll('.evento')).map((e) => normalizar(e.textContent));
    expect(eventos).toEqual([
      'Lançamento criado01/12/2026 10:30',
      'Lançamento editado02/12/2026 09:00Valor: R$ 100,00 → R$ 120,00',
    ]);
    expect(el().querySelector('a[href="/financeiro/lancamentos/5/editar"]')).not.toBeNull();
  });

  it('shows cancellation data and hides editing for paid and cancelled entries', async () => {
    await abrir();
    responder(
      lancamento({
        status: 'CANCELADO',
        dataCancelamento: '2026-12-03T10:00:00-03:00',
        motivoCancelamento: 'desistiu',
      }),
      [
        evento({ id: 1 }),
        evento({ id: 2, tipoEvento: 'TRANSICAO_STATUS', statusAnterior: 'PENDENTE', statusNovo: 'CANCELADO', motivo: 'desistiu' }),
      ],
    );
    expect(meta()['Cancelamento']).toBe('03/12/2026 10:00 · desistiu');
    expect(el().querySelector('.evento__motivo')!.textContent).toContain('Motivo: desistiu');
    expect(el().querySelector('a[href$="/editar"]')).toBeNull();
    expect(normalizar(el().querySelector('.chips')!.textContent)).toContain('Cancelado');
  });

  it('shows an empty history message', async () => {
    await abrir();
    responder(lancamento(), []);
    expect(el().textContent).toContain('Nenhum evento registrado para este lançamento.');
  });

  it('shows a history error with retry without hiding the details', async () => {
    await abrir();
    http.expectOne(URL).flush(lancamento());
    http.expectOne(`${URL}/historico`).flush(null, { status: 500, statusText: 'Error' });
    harness.detectChanges();

    expect(el().querySelector('h2')!.textContent).toBe('Atendimento');
    expect(el().querySelector('#historico-title')!.closest('section')!.querySelector('[role="alert"]')!.textContent).toContain(
      'Não foi possível carregar',
    );
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.includes('Tentar novamente'))!.click();
    http.expectOne(`${URL}/historico`).flush([evento({})]);
    harness.detectChanges();
    expect(el().querySelectorAll('.evento')).toHaveLength(1);
  });

  it('shows 404 for an entry that does not exist', async () => {
    await abrir();
    http.expectOne(URL).flush(null, { status: 404, statusText: 'Not Found' });
    http.expectOne(`${URL}/historico`).flush(null, { status: 404, statusText: 'Not Found' });
    harness.detectChanges();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain('Lançamento não encontrado');
  });
});
