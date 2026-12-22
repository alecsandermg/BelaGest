import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/interceptors/auth.interceptor';
import { Agendamento } from '../agendamento.model';
import { AgendamentoCancelamentoResponse, ReceitaEstornavel } from '../agendamento-cancelamento.model';
import { AgendamentoService } from '../agendamento.service';
import { AgendamentoCancelamento } from './agendamento-cancelamento';

@Component({
  imports: [AgendamentoCancelamento],
  template: `<app-agendamento-cancelamento
    [agendamento]="agendamento()"
    (cancelado)="resposta.set($event)"
    (fechar)="fechado.set(true)"
  />`,
})
class Host {
  readonly agendamento = signal(AGENDAMENTO);
  readonly resposta = signal<AgendamentoCancelamentoResponse | null>(null);
  readonly fechado = signal(false);
}

const URL = `${environment.apiUrl}/api/agendamentos/7`;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const normalizar = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();

const AGENDAMENTO = {
  id: 7,
  clienteId: 1,
  clienteNome: 'Carla',
  dataHoraInicio: '2026-12-12T13:00:00-03:00',
  dataHoraFim: '2026-12-12T14:00:00-03:00',
  status: 'AGENDADO',
  precoTotal: 300,
} as Agendamento;

const receita = (id: number, original: number, estornado: number, extra: Partial<ReceitaEstornavel> = {}): ReceitaEstornavel => ({
  receitaId: id,
  descricao: `Sinal ${id}`,
  valorOriginal: original,
  dataPagamentoOriginal: '2026-12-01',
  formaPagamentoOriginal: 'PIX',
  valorJaEstornado: estornado,
  valorRestanteEstornavel: Math.round((original - estornado) * 100) / 100,
  ...extra,
});

const cancelamentoOk = (estornos = 0): AgendamentoCancelamentoResponse => ({
  agendamento: { ...AGENDAMENTO, status: 'CANCELADO' },
  estornos: Array.from({ length: estornos }, (_, i) => ({
    estornoId: 100 + i,
    receitaId: 1,
    valorEstorno: 1,
    dataPagamentoEstorno: '2026-12-10',
    formaPagamentoEstorno: 'PIX' as const,
  })),
  receitasPendentesCanceladas: [],
});

describe('AgendamentoCancelamento', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<Host>;
  const el = () => fixture.nativeElement as HTMLElement;
  const detectar = () => fixture.detectChanges();
  const botao = (texto: string) =>
    Array.from(el().querySelectorAll('button')).find((b) => b.textContent?.trim() === texto) as HTMLButtonElement;
  const clicar = (e: Element) => {
    (e as HTMLElement).click();
    detectar();
  };
  const definir = (id: string, valor: string) => {
    const c = el().querySelector<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(`#${id}`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('change'));
    detectar();
  };
  const total = (nome: string) => normalizar(el().querySelector(`[data-total="${nome}"]`)!.textContent);
  const erro = () => normalizar(el().querySelector('.form-error')?.textContent);
  const abrir = (receitas: ReceitaEstornavel[]) => {
    fixture = TestBed.createComponent(Host);
    detectar();
    http.expectOne(`${URL}/receitas-estornaveis`).flush(receitas);
    detectar();
  };
  const post = () => http.expectOne((r) => r.url === `${URL}/cancelamento` && r.method === 'POST');

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-10T15:00:00Z'));
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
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

  it('loads the refundable revenues once and shows loading first', () => {
    fixture = TestBed.createComponent(Host);
    detectar();
    expect(el().textContent).toContain('Verificando valores recebidos');
    http.expectOne(`${URL}/receitas-estornaveis`).flush([]);
    detectar();
    expect(el().textContent).not.toContain('Verificando');
  });

  it('shows an error with retry when the revenues cannot be loaded and never offers to cancel blindly', () => {
    fixture = TestBed.createComponent(Host);
    detectar();
    http.expectOne(`${URL}/receitas-estornaveis`).flush(null, { status: 500, statusText: 'Error' });
    detectar();
    expect(el().querySelector('[role="alert"]')!.textContent).toContain('Não foi possível carregar');
    expect(botao('Confirmar cancelamento')).toBeUndefined();

    clicar(botao('Tentar novamente'));
    http.expectOne(`${URL}/receitas-estornaveis`).flush([]);
    detectar();
    expect(botao('Confirmar cancelamento')).toBeDefined();
  });

  describe('without received amounts', () => {
    it('cancels directly with only the reason', () => {
      abrir([]);
      expect(el().textContent).toContain('Nenhum valor foi recebido');
      definir('motivo-7', ' mudou de ideia ');
      clicar(botao('Confirmar cancelamento'));
      const req = post();
      expect(req.request.body).toEqual({ motivo: 'mudou de ideia' });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(cancelamentoOk());
      detectar();
      expect(fixture.componentInstance.resposta()!.agendamento.status).toBe('CANCELADO');
    });

    it('also accepts a body with no fields', () => {
      abrir([]);
      clicar(botao('Confirmar cancelamento'));
      const req = post();
      expect(req.request.body).toEqual({});
      req.flush(cancelamentoOk());
    });
  });

  describe('with received amounts', () => {
    it('explains the zero net rule and shows each revenue, what was received, refunded and available', () => {
      abrir([receita(1, 200, 50), receita(2, 100, 100)]);
      expect(normalizar(el().textContent)).toContain('só pode ser cancelado quando o valor líquido recebido for zero');
      expect(normalizar(el().textContent)).toContain('numa única operação');
      expect(normalizar(el().querySelector('[data-receita="1"] legend')!.textContent)).toBe('Sinal 1');
      const dados = Object.fromEntries(
        Array.from(el().querySelectorAll('[data-receita="1"] .receita__dados > div')).map((d) => [
          normalizar(d.querySelector('dt')!.textContent),
          normalizar(d.querySelector('dd')!.textContent),
        ]),
      );
      expect(dados).toEqual({
        Recebido: 'R$ 200,00 em 01/12/2026 (Pix)',
        'Já estornado': 'R$ 50,00',
        'Disponível para estorno': 'R$ 150,00',
      });
      expect(normalizar(el().querySelector('[data-receita="2"]')!.textContent)).toContain('Totalmente estornada');
      expect(el().querySelector('#est-valor-2')).toBeNull();
      expect(total('recebido')).toBe('R$ 150,00');
      expect(total('a-estornar')).toBe('R$ 150,00');
      expect(total('informado')).toBe('R$ 150,00'); // pre-filled with the full balance
      expect(total('faltante')).toBe('R$ 0,00');
    });

    it('pre-fills the whole refundable balance with the original method and today, and submits all refunds with one key in one request', () => {
      abrir([receita(1, 200, 50), receita(2, 80, 0, { formaPagamentoOriginal: 'DINHEIRO' })]);
      expect((el().querySelector('#est-valor-1') as HTMLInputElement).value).toBe('150');
      expect((el().querySelector('#est-forma-2') as HTMLSelectElement).value).toBe('DINHEIRO');
      expect((el().querySelector('#est-data-1') as HTMLInputElement).value).toBe('2026-12-10');
      http.expectNone((r) => r.url.includes('/estornos')); // nothing registered independently

      definir('motivo-7', 'Cliente desistiu');
      clicar(botao('Confirmar cancelamento'));
      const req = post();
      expect(req.request.body).toEqual({
        motivo: 'Cliente desistiu',
        estornos: [
          { receitaId: 1, valorEstorno: 150, dataPagamentoEstorno: '2026-12-10', formaPagamentoEstorno: 'PIX' },
          { receitaId: 2, valorEstorno: 80, dataPagamentoEstorno: '2026-12-10', formaPagamentoEstorno: 'DINHEIRO' },
        ],
      });
      expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
      req.flush(cancelamentoOk(2));
      detectar();
      expect(fixture.componentInstance.resposta()!.estornos).toHaveLength(2);
    });

    it('supports a partial refund per revenue, recomputing totals, and refuses to cancel while a balance remains', () => {
      abrir([receita(1, 200, 0), receita(2, 100, 0)]);
      definir('est-valor-1', '120');
      expect(total('informado')).toBe('R$ 220,00');
      expect(total('faltante')).toBe('R$ 80,00');

      clicar(botao('Confirmar cancelamento'));
      http.expectNone((r) => r.method === 'POST');
      expect(erro()).toBe(
        'Ainda restam R$ 80,00 a estornar. O agendamento só pode ser cancelado quando o valor líquido recebido for zero.',
      );

      definir('est-valor-1', '200'); // back to a full refund
      expect(total('faltante')).toBe('R$ 0,00');
      clicar(botao('Confirmar cancelamento'));
      post().flush(cancelamentoOk(2));
    });

    it('lets a revenue be refunded in a first request by leaving another at zero only when the sum covers the total', () => {
      abrir([receita(1, 200, 0), receita(2, 100, 0)]);
      definir('est-valor-2', '0');
      clicar(botao('Confirmar cancelamento'));
      expect(erro()).toContain('Ainda restam R$ 100,00');
      http.expectNone((r) => r.method === 'POST');
    });

    it.each([
      ['above the balance', 'est-valor-1', '200.01', 'não pode exceder o saldo estornável de R$ 200,00'],
      ['with too many decimals', 'est-valor-1', '10.123', '2 casas decimais'],
      ['with a future date', 'est-data-1', '2026-12-11', 'não pode estar no futuro'],
      ['before the payment date', 'est-data-1', '2026-11-30', 'não pode ser anterior ao pagamento (01/12/2026)'],
      ['without a method', 'est-forma-1', '', 'Selecione a forma de devolução'],
    ])('validates a refund %s', (_nome, campo, valor, mensagem) => {
      abrir([receita(1, 200, 0)]);
      definir(campo, valor);
      clicar(botao('Confirmar cancelamento'));
      expect(erro()).toContain(mensagem);
      http.expectNone((r) => r.method === 'POST');
    });

    it('prevents duplicate submissions while the request is in progress', () => {
      abrir([receita(1, 200, 0)]);
      clicar(botao('Confirmar cancelamento'));
      clicar(botao('Cancelando…'));
      expect(botao('Voltar').disabled).toBe(true);
      post().flush(cancelamentoOk(1));
    });
  });

  describe('idempotency and errors', () => {
    it('reuses the same key for an identical retry after network and server errors', () => {
      abrir([receita(1, 200, 0)]);
      clicar(botao('Confirmar cancelamento'));
      const primeira = post();
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.error(new ProgressEvent('error'));
      detectar();
      expect(el().querySelector('.cancel__erro')!.textContent).toContain('conectar ao servidor');

      clicar(botao('Confirmar cancelamento'));
      const segunda = post();
      expect(segunda.request.headers.get('Idempotency-Key')).toBe(chave);
      segunda.flush(null, { status: 500, statusText: 'Error' });
      detectar();
      expect(el().querySelector('.cancel__erro')!.textContent).toContain('Não foi possível cancelar o agendamento');

      clicar(botao('Confirmar cancelamento'));
      const terceira = post();
      expect(terceira.request.headers.get('Idempotency-Key')).toBe(chave);
      terceira.error(new ProgressEvent('error'));
    });

    it('generates a new key when the payload changes and keeps what the user typed', () => {
      abrir([receita(1, 200, 0)]);
      definir('motivo-7', 'primeiro motivo');
      clicar(botao('Confirmar cancelamento'));
      const primeira = post();
      const chave = primeira.request.headers.get('Idempotency-Key');
      primeira.flush(null, { status: 500, statusText: 'Error' });
      detectar();
      expect((el().querySelector('#motivo-7') as HTMLTextAreaElement).value).toBe('primeiro motivo');
      expect((el().querySelector('#est-valor-1') as HTMLInputElement).value).toBe('200');

      definir('motivo-7', 'outro motivo');
      clicar(botao('Confirmar cancelamento'));
      const segunda = post();
      expect(segunda.request.headers.get('Idempotency-Key')).not.toBe(chave);
      segunda.error(new ProgressEvent('error'));
    });

    it('shows backend conflicts and validation errors without losing the form, and can refresh the values explicitly', () => {
      abrir([receita(1, 200, 0)]);
      definir('est-valor-1', '200');
      definir('motivo-7', 'x');
      clicar(botao('Confirmar cancelamento'));
      post().flush(
        { message: 'Para cancelar o agendamento, todo o valor recebido deve ser estornado. Ainda restam R$ 50.00.' },
        { status: 409, statusText: 'Conflict' },
      );
      detectar();
      expect(el().querySelector('.cancel__erro')!.textContent).toContain('Ainda restam R$ 50.00');
      expect((el().querySelector('#est-valor-1') as HTMLInputElement).value).toBe('200');
      expect((el().querySelector('#motivo-7') as HTMLTextAreaElement).value).toBe('x');

      clicar(botao('Confirmar cancelamento'));
      post().flush(
        { message: 'Dados inválidos', errors: [{ field: 'estornos[0].valorEstorno', message: 'O valor do estorno deve ser maior que zero' }] },
        { status: 400, statusText: 'Bad Request' },
      );
      detectar();
      expect(el().querySelector('.cancel__erro')!.textContent).toContain('O valor do estorno deve ser maior que zero');

      clicar(botao('Atualizar valores'));
      http.expectOne(`${URL}/receitas-estornaveis`).flush([receita(1, 200, 150)]);
      detectar();
      expect(total('a-estornar')).toBe('R$ 50,00');
    });

    it('uses a fresh key for a new cancellation after a successful one', () => {
      const servico = TestBed.inject(AgendamentoService);
      let primeira: string | null = null;
      servico.cancelarComEstornos(7, { motivo: 'a' }).subscribe({ error: () => undefined });
      const r1 = post();
      primeira = r1.request.headers.get('Idempotency-Key');
      r1.flush(cancelamentoOk());
      servico.cancelarComEstornos(7, { motivo: 'a' }).subscribe({ error: () => undefined });
      const r2 = post();
      expect(r2.request.headers.get('Idempotency-Key')).not.toBe(primeira);
      r2.error(new ProgressEvent('error'));
    });

    it('closes without calling anything when the user goes back', () => {
      abrir([receita(1, 200, 0)]);
      clicar(botao('Voltar'));
      expect(fixture.componentInstance.fechado()).toBe(true);
      http.expectNone((r) => r.method === 'POST');
    });
  });
});
