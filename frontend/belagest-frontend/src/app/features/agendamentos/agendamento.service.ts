import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import {
  Agendamento,
  AgendamentoRequest,
  AgendamentoStatus,
  AgendamentoStatusRequest,
} from './agendamento.model';

@Injectable({ providedIn: 'root' })
export class AgendamentoService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/agendamentos`;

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

  alterarStatus(id: number, status: AgendamentoStatus, motivo?: string): Observable<Agendamento> {
    const dados: AgendamentoStatusRequest = motivo ? { status, motivo } : { status };
    return this.http.patch<Agendamento>(`${this.url}/${id}/status`, dados);
  }
}

export type OperacaoAgendamento = 'carregar' | 'salvar' | 'status';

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
  };
  return `Não foi possível ${acao[operacao]}. Tente novamente em instantes.`;
}
