import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { ChaveIdempotente } from '../financeiro/lancamento.service';
import { API_BASE_URL } from '../../core/config/api.config';
import {
  Agendamento,
  AgendamentoRequest,
  AgendamentoStatus,
  AgendamentoStatusRequest,
} from './agendamento.model';
import {
  AgendamentoCancelamentoRequest,
  AgendamentoCancelamentoResponse,
  ReceitaEstornavel,
} from './agendamento-cancelamento.model';

@Injectable({ providedIn: 'root' })
export class AgendamentoService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/agendamentos`;
  private readonly chavesDeCancelamento = new Map<number, ChaveIdempotente>();

  /** Lists by start time: `inicio` inclusive, `fim` exclusive (ISO-8601 with offset). */
  listarPorPeriodo(inicio: string, fim: string): Observable<Agendamento[]> {
    const params = new HttpParams().set('inicio', inicio).set('fim', fim);
    return this.http.get<Agendamento[]>(this.url, { params });
  }

  buscar(id: number): Observable<Agendamento> {
    return this.http.get<Agendamento>(`${this.url}/${id}`);
  }

  criar(dados: AgendamentoRequest): Observable<Agendamento> {
    return this.http.post<Agendamento>(this.url, dados);
  }

  atualizar(id: number, dados: AgendamentoRequest): Observable<Agendamento> {
    return this.http.put<Agendamento>(`${this.url}/${id}`, dados);
  }

  /** Paid revenues of the appointment with what was already refunded and what still can be. */
  receitasEstornaveis(id: number): Observable<ReceitaEstornavel[]> {
    return this.http.get<ReceitaEstornavel[]>(`${this.url}/${id}/receitas-estornaveis`);
  }

  /**
   * Atomic cancellation: refunds, pending revenues, the appointment and the history are handled by
   * the backend in one transaction. The Idempotency-Key is kept per appointment and reused while the
   * request is identical (retry after a network or server error); a changed request gets a new key.
   */
  cancelarComEstornos(
    id: number,
    dados: AgendamentoCancelamentoRequest,
  ): Observable<AgendamentoCancelamentoResponse> {
    let chave = this.chavesDeCancelamento.get(id);
    if (!chave) {
      chave = new ChaveIdempotente();
      this.chavesDeCancelamento.set(id, chave);
    }
    const valor = chave.obter(JSON.stringify(dados));
    return this.http
      .post<AgendamentoCancelamentoResponse>(`${this.url}/${id}/cancelamento`, dados, {
        headers: { 'Idempotency-Key': valor },
      })
      .pipe(
        tap(() => {
          this.chavesDeCancelamento.delete(id);
        }),
      );
  }

  alterarStatus(id: number, status: AgendamentoStatus, motivo?: string): Observable<Agendamento> {
    const dados: AgendamentoStatusRequest = motivo ? { status, motivo } : { status };
    return this.http.patch<Agendamento>(`${this.url}/${id}/status`, dados);
  }
}

export type OperacaoAgendamento = 'carregar' | 'salvar' | 'status' | 'cancelar';

export const naoAutorizado = (error: unknown): boolean =>
  error instanceof HttpErrorResponse && error.status === 401;

/** Translates an HTTP failure into a user-facing Portuguese message. */
export function mensagemDeErro(error: unknown, operacao: OperacaoAgendamento): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  const daApi =
    error instanceof HttpErrorResponse && typeof error.error?.message === 'string'
      ? (error.error.message as string)
      : null;

  if (status === 401) return 'Sua sessão expirou. Entre novamente para continuar.';
  if (status === 404) return daApi ?? 'Agendamento não encontrado.';
  if (status === 409) return daApi ?? 'Esta operação conflita com o estado atual da agenda.';
  if (status === 400 && operacao !== 'carregar')
    return daApi ?? 'Verifique os dados informados e tente novamente.';
  if (status === 0)
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';

  const acao = {
    carregar: 'carregar os dados',
    salvar: 'salvar o agendamento',
    status: 'alterar o status do agendamento',
    cancelar: 'cancelar o agendamento',
  };
  return `Não foi possível ${acao[operacao]}. Tente novamente em instantes.`;
}
