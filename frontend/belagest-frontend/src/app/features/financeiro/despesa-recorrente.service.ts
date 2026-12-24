import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import { mensagemDeErroApi } from './financeiro-erros';

/**
 * Mirrors DespesaRecorrenteResponse. `competenciaInicio`/`competenciaFim` are the first day of the
 * month of the first/last competence to generate (`competenciaFim` null = no end).
 */
export interface DespesaRecorrente {
  id: number;
  descricao: string;
  valor: number;
  categoriaId: number;
  categoriaNome: string;
  diaVencimento: number;
  antecedenciaDias: number;
  competenciaInicio: string;
  competenciaFim: string | null;
  ativa: boolean;
  dataDesativacao: string | null;
  dataCriacao: string;
  dataAtualizacao: string;
}

/**
 * Body of POST and PUT. `dataInicio`/`dataFim` are civil dates: the first competence is the one of
 * the first due date on or after `dataInicio`, the last is the one of the last due date up to `dataFim`.
 */
export interface DespesaRecorrenteRequest {
  descricao: string;
  valor: number;
  categoriaId: number;
  diaVencimento: number;
  antecedenciaDias: number;
  dataInicio: string;
  dataFim?: string;
}

/** Recurring expenses. The backend scheduler generates the monthly occurrences, never the frontend. */
@Injectable({ providedIn: 'root' })
export class DespesaRecorrenteService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/despesas-recorrentes`;

  listar(ativa?: boolean): Observable<DespesaRecorrente[]> {
    let params = new HttpParams();
    if (ativa !== undefined) params = params.set('ativa', ativa);
    return this.http.get<DespesaRecorrente[]>(this.url, { params });
  }

  buscar(id: number): Observable<DespesaRecorrente> {
    return this.http.get<DespesaRecorrente>(`${this.url}/${id}`);
  }

  criar(dados: DespesaRecorrenteRequest): Observable<DespesaRecorrente> {
    return this.http.post<DespesaRecorrente>(this.url, dados);
  }

  atualizar(id: number, dados: DespesaRecorrenteRequest): Observable<DespesaRecorrente> {
    return this.http.put<DespesaRecorrente>(`${this.url}/${id}`, dados);
  }

  /** There is no reactivation endpoint: deactivating is final. */
  desativar(id: number): Observable<DespesaRecorrente> {
    return this.http.patch<DespesaRecorrente>(`${this.url}/${id}/desativacao`, null);
  }
}

export const mensagemDeErroRecorrente = (
  error: unknown,
  acao: 'carregar' | 'salvar' | 'desativar' = 'carregar',
): string =>
  mensagemDeErroApi(error, {
    acao: {
      carregar: 'carregar as despesas recorrentes',
      salvar: 'salvar a despesa recorrente',
      desativar: 'desativar a despesa recorrente',
    }[acao],
    naoEncontrado: 'Despesa recorrente não encontrada.',
    conflito: 'Esta operação conflita com o estado atual da despesa recorrente.',
  });
