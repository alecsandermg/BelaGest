import { HttpClient, HttpErrorResponse, HttpHeaders, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, Subscription } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import { Lancamento, Pagina, TipoCategoria } from './financeiro.model';
import {
  CategoriaFinanceira,
  CorrecaoRequest,
  EstornoRequest,
  FiltroLancamentos,
  HistoricoLancamento,
  LancamentoEdicaoRequest,
  LancamentoRequest,
  PagamentoRequest,
} from './lancamento.model';

const CABECALHO_IDEMPOTENCIA = 'Idempotency-Key';
const PAGINAS_MAXIMAS = 5;

/** Transactions (/api/lancamentos CRUD) and the financial categories used to classify them. */
@Injectable({ providedIn: 'root' })
export class LancamentoService {
  private readonly http = inject(HttpClient);
  private readonly base = inject(API_BASE_URL);
  private readonly url = `${this.base}/api/lancamentos`;
  private readonly chaves = new Map<string, ChaveIdempotente>();

  /** Only filled filters become query parameters. */
  listar(filtro: FiltroLancamentos = {}): Observable<Pagina<Lancamento>> {
    let params = new HttpParams();
    for (const [chave, valor] of Object.entries(filtro)) {
      if (valor !== undefined && valor !== null && valor !== '') params = params.set(chave, valor);
    }
    return this.http.get<Pagina<Lancamento>>(this.url, { params });
  }

  buscar(id: number): Observable<Lancamento> {
    return this.http.get<Lancamento>(`${this.url}/${id}`);
  }

  /** `chave` (Idempotency-Key) is required by the backend only when creating a PAGO entry. */
  criar(dados: LancamentoRequest, chave?: string): Observable<Lancamento> {
    return this.http.post<Lancamento>(this.url, dados, { headers: cabecalho(chave) });
  }

  atualizar(id: number, dados: LancamentoEdicaoRequest): Observable<Lancamento> {
    return this.http.put<Lancamento>(`${this.url}/${id}`, dados);
  }

  pagar(id: number, dados: PagamentoRequest, chave: string): Observable<Lancamento> {
    return this.http.patch<Lancamento>(`${this.url}/${id}/pagamento`, dados, {
      headers: cabecalho(chave),
    });
  }

  /** Full or partial refund of the paid revenue `id`; the Idempotency-Key is required. */
  estornar(id: number, dados: EstornoRequest, chave: string): Observable<Lancamento> {
    return this.http.post<Lancamento>(`${this.url}/${id}/estornos`, dados, {
      headers: cabecalho(chave),
    });
  }

  /** Correction of refund `estornoId`: creates a compensating paid revenue. */
  corrigir(estornoId: number, dados: CorrecaoRequest, chave: string): Observable<Lancamento> {
    return this.http.post<Lancamento>(`${this.url}/${estornoId}/correcao`, dados, {
      headers: cabecalho(chave),
    });
  }

  /**
   * Paid refunds of a revenue, read from the listing (the API has no per-revenue refund endpoint
   * outside appointments). Reads at most `PAGINAS_MAXIMAS` pages; `completo` is false if more exist.
   */
  estornosDe(receitaId: number): Observable<{ estornos: Lancamento[]; completo: boolean }> {
    return new Observable((observer) => {
      const acumulado: Lancamento[] = [];
      let inscricao: Subscription | undefined;
      const buscar = (pagina: number): void => {
        inscricao = this.listar({ tipo: 'ESTORNO', status: 'PAGO', pagina, tamanho: 100 }).subscribe({
          next: (r) => {
            acumulado.push(...r.conteudo.filter((e) => e.origemId === receitaId));
            if (pagina + 1 < r.totalPaginas && pagina + 1 < PAGINAS_MAXIMAS) {
              buscar(pagina + 1);
            } else {
              observer.next({ estornos: acumulado, completo: pagina + 1 >= r.totalPaginas });
              observer.complete();
            }
          },
          error: (e: unknown) => observer.error(e),
        });
      };
      buscar(0);
      return () => inscricao?.unsubscribe();
    });
  }

  /** Idempotency-Key holder of one logical operation, kept while the user retries it. */
  chaveDe(escopo: string): ChaveIdempotente {
    let chave = this.chaves.get(escopo);
    if (!chave) {
      chave = new ChaveIdempotente();
      this.chaves.set(escopo, chave);
    }
    return chave;
  }

  concluirChave(escopo: string): void {
    this.chaves.get(escopo)?.concluir();
    this.chaves.delete(escopo);
  }

  chaveDePagamento(id: number): ChaveIdempotente {
    return this.chaveDe(`pagamento:${id}`);
  }

  concluirPagamento(id: number): void {
    this.concluirChave(`pagamento:${id}`);
  }

  /** The reason is optional; without it no body is sent. */
  cancelar(id: number, motivo?: string): Observable<Lancamento> {
    return this.http.patch<Lancamento>(`${this.url}/${id}/cancelamento`, motivo ? { motivo } : null);
  }

  historico(id: number): Observable<HistoricoLancamento[]> {
    return this.http.get<HistoricoLancamento[]>(`${this.url}/${id}/historico`);
  }

  /** Categories of the signed-in user; inactive ones only when asked for (old entries keep them). */
  categorias(tipo?: TipoCategoria, incluirInativas = false): Observable<CategoriaFinanceira[]> {
    let params = new HttpParams();
    if (tipo) params = params.set('tipo', tipo);
    if (incluirInativas) params = params.set('incluirInativas', true);
    return this.http.get<CategoriaFinanceira[]>(`${this.base}/api/categorias-financeiras`, {
      params,
    });
  }
}

const cabecalho = (chave?: string): HttpHeaders | undefined =>
  chave ? new HttpHeaders({ [CABECALHO_IDEMPOTENCIA]: chave }) : undefined;

export type OperacaoLancamento = 'carregar' | 'salvar' | 'pagar' | 'cancelar';

/** Translates an HTTP failure into a user-facing Portuguese message (never the raw exception). */
export function mensagemDeErroLancamento(
  error: unknown,
  operacao: OperacaoLancamento = 'carregar',
): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  const daApi =
    error instanceof HttpErrorResponse && typeof error.error?.message === 'string'
      ? (error.error.message as string)
      : null;

  if (status === 401) return 'Sua sessão expirou. Entre novamente para continuar.';
  if (status === 404) return daApi ?? 'Lançamento não encontrado.';
  if (status === 409)
    return (
      daApi ??
      'Esta operação conflita com o estado atual do lançamento. Atualize a lista e tente novamente.'
    );
  if (status === 400)
    return daApi ?? (operacao === 'carregar'
      ? 'Os filtros informados são inválidos.'
      : 'Verifique os dados informados e tente novamente.');
  if (status === 0)
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';

  const acao: Record<OperacaoLancamento, string> = {
    carregar: 'carregar os lançamentos',
    salvar: 'salvar o lançamento',
    pagar: 'registrar o pagamento',
    cancelar: 'cancelar o lançamento',
  };
  return `Não foi possível ${acao[operacao]}. Tente novamente em instantes.`;
}

/**
 * A v4 UUID. crypto.randomUUID only exists in secure contexts, and the app may be served over
 * plain http on the local network, so fall back to getRandomValues (available everywhere).
 */
export function gerarUuid(): string {
  const c = globalThis.crypto;
  if (typeof c?.randomUUID === 'function') return c.randomUUID();
  const b = c.getRandomValues(new Uint8Array(16));
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

/**
 * Holds the Idempotency-Key of one logical operation. The same key is returned while the
 * operation is the same (same signature), so a retry after an uncertain network result replays
 * the original request; changing the data, or finishing successfully, starts a new operation.
 */
export class ChaveIdempotente {
  private chave: string | null = null;
  private assinatura: string | null = null;

  obter(assinatura: string): string {
    if (this.chave === null || this.assinatura !== assinatura) {
      this.chave = gerarUuid();
      this.assinatura = assinatura;
    }
    return this.chave;
  }

  concluir(): void {
    this.chave = null;
    this.assinatura = null;
  }
}
