import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import {
  FiltroPendentes,
  Lancamento,
  Pagina,
  RelatorioCategorias,
  ResumoFinanceiro,
} from './financeiro.model';

@Injectable({ providedIn: 'root' })
export class FinanceiroService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/lancamentos`;

  /** `inicio` and `fim` are civil dates (YYYY-MM-DD), inclusive; the backend wants both or neither. */
  resumo(inicio: string, fim: string): Observable<ResumoFinanceiro> {
    return this.http.get<ResumoFinanceiro>(`${this.url}/resumo`, { params: periodo(inicio, fim) });
  }

  categorias(inicio: string, fim: string): Observable<RelatorioCategorias> {
    return this.http.get<RelatorioCategorias>(`${this.url}/relatorio/categorias`, {
      params: periodo(inicio, fim),
    });
  }

  /** Pending revenues, regardless of period. */
  aReceber(filtro: FiltroPendentes = {}): Observable<Pagina<Lancamento>> {
    return this.http.get<Pagina<Lancamento>>(`${this.url}/a-receber`, { params: pendentes(filtro) });
  }

  /** Pending expenses, regardless of period. */
  aPagar(filtro: FiltroPendentes = {}): Observable<Pagina<Lancamento>> {
    return this.http.get<Pagina<Lancamento>>(`${this.url}/a-pagar`, { params: pendentes(filtro) });
  }
}

const periodo = (inicio: string, fim: string) => new HttpParams().set('inicio', inicio).set('fim', fim);

function pendentes(filtro: FiltroPendentes): HttpParams {
  let params = new HttpParams();
  if (filtro.vencimento) params = params.set('vencimento', filtro.vencimento);
  if (filtro.categoriaId !== undefined) params = params.set('categoriaId', filtro.categoriaId);
  if (filtro.clienteId !== undefined) params = params.set('clienteId', filtro.clienteId);
  if (filtro.pagina !== undefined) params = params.set('pagina', filtro.pagina);
  if (filtro.tamanho !== undefined) params = params.set('tamanho', filtro.tamanho);
  return params;
}

/** Translates an HTTP failure into a user-facing Portuguese message. */
export function mensagemDeErroFinanceiro(error: unknown): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  const daApi =
    error instanceof HttpErrorResponse && typeof error.error?.message === 'string'
      ? (error.error.message as string)
      : null;

  if (status === 401) return 'Sua sessão expirou. Entre novamente para continuar.';
  if (status === 400) return daApi ?? 'O período informado é inválido.';
  if (status === 0)
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';
  return 'Não foi possível carregar os dados financeiros. Tente novamente em instantes.';
}
