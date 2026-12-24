import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import { Cliente, ClienteRequest } from './cliente.model';

@Injectable({ providedIn: 'root' })
export class ClienteService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/clientes`;

  listar(): Observable<Cliente[]> {
    return this.http.get<Cliente[]>(this.url);
  }

  buscar(id: number): Observable<Cliente> {
    return this.http.get<Cliente>(`${this.url}/${id}`);
  }

  cadastrar(dados: ClienteRequest): Observable<Cliente> {
    return this.http.post<Cliente>(this.url, dados);
  }

  atualizar(id: number, dados: ClienteRequest): Observable<Cliente> {
    return this.http.put<Cliente>(`${this.url}/${id}`, dados);
  }

  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`);
  }
}

export type ClienteOperacao = 'carregar' | 'salvar' | 'excluir';

/** Translates an HTTP failure into a user-facing Portuguese message. */
export function mensagemDeErro(error: unknown, operacao: ClienteOperacao): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;

  if (status === 404) {
    return 'Cliente não encontrada.';
  }
  if (status === 409 && operacao === 'excluir') {
    return 'Esta cliente possui fichas de anamnese associadas e não pode ser excluída.';
  }
  if (status === 400 && operacao === 'salvar') {
    return 'Verifique os dados informados e tente novamente.';
  }
  if (status === 0) {
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';
  }

  const acao = { carregar: 'carregar os dados', salvar: 'salvar a cliente', excluir: 'excluir a cliente' };
  return `Não foi possível ${acao[operacao]}. Tente novamente em instantes.`;
}
