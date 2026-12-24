import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../../core/config/api.config';
import { AnamneseDetalhe, AnamneseRequest, AnamneseResumo } from './anamnese.model';

/** Health data: responses are never cached or persisted here. */
@Injectable({ providedIn: 'root' })
export class AnamneseService {
  private readonly http = inject(HttpClient);
  private readonly apiUrl = inject(API_BASE_URL);

  /** Newest version first, as ordered by the API. */
  listar(clienteId: number): Observable<AnamneseResumo[]> {
    return this.http.get<AnamneseResumo[]>(this.url(clienteId));
  }

  buscarPorVersao(clienteId: number, versao: number): Observable<AnamneseDetalhe> {
    return this.http.get<AnamneseDetalhe>(`${this.url(clienteId)}/${versao}`);
  }

  criar(clienteId: number, dados: AnamneseRequest): Observable<AnamneseDetalhe> {
    return this.http.post<AnamneseDetalhe>(this.url(clienteId), dados);
  }

  private url(clienteId: number): string {
    return `${this.apiUrl}/api/clientes/${clienteId}/anamneses`;
  }
}

/** Translates an HTTP failure into a user-facing Portuguese message. */
export function mensagemDeErroAnamnese(error: unknown): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;

  if (status === 401) return 'Sua sessão expirou. Entre novamente para continuar.';
  if (status === 403) return 'Você não tem permissão para acessar estas anamneses.';
  if (status === 404) return 'Anamnese não encontrada.';
  if (status === 0) {
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';
  }
  return 'Não foi possível carregar a anamnese. Tente novamente em instantes.';
}

export function mensagemDeErroAoSalvar(error: unknown): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;

  if (status === 401) return 'Sua sessão expirou. Entre novamente e refaça o envio.';
  if (status === 403) return 'Você não tem permissão para salvar esta anamnese.';
  if (status === 404) return 'Cliente não encontrada.';
  if (status === 400) return 'Não foi possível salvar. Confira os dados e tente novamente.';
  // The API has no idempotency key: the record may have been saved before the failure
  return 'Não foi possível confirmar o salvamento. Antes de tentar novamente, confira o histórico da cliente em outra aba.';
}
