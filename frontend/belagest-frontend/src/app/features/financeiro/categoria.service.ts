import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import { mensagemDeErroApi } from './financeiro-erros';
import { TipoCategoria } from './financeiro.model';
import { CategoriaFinanceira } from './lancamento.model';

/** Body of POST /api/categorias-financeiras. */
export interface CategoriaRequest {
  nome: string;
  tipo: TipoCategoria;
}

/** Body of PUT: only the name changes (the type is immutable and not sent). */
export interface CategoriaRenomeacaoRequest {
  nome: string;
}

/** Category management. Categories are never deleted, only deactivated. */
@Injectable({ providedIn: 'root' })
export class CategoriaService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/categorias-financeiras`;

  /** The first request of a user makes the backend create the default categories. */
  listar(tipo?: TipoCategoria, incluirInativas = false): Observable<CategoriaFinanceira[]> {
    let params = new HttpParams();
    if (tipo) params = params.set('tipo', tipo);
    if (incluirInativas) params = params.set('incluirInativas', true);
    return this.http.get<CategoriaFinanceira[]>(this.url, { params });
  }

  criar(dados: CategoriaRequest): Observable<CategoriaFinanceira> {
    return this.http.post<CategoriaFinanceira>(this.url, dados);
  }

  renomear(id: number, dados: CategoriaRenomeacaoRequest): Observable<CategoriaFinanceira> {
    return this.http.put<CategoriaFinanceira>(`${this.url}/${id}`, dados);
  }

  alterarAtivacao(id: number, ativa: boolean): Observable<CategoriaFinanceira> {
    return this.http.patch<CategoriaFinanceira>(`${this.url}/${id}/ativacao`, { ativa });
  }
}

export const mensagemDeErroCategoria = (
  error: unknown,
  acao: 'carregar' | 'criar' | 'renomear' | 'alterar' = 'carregar',
): string =>
  mensagemDeErroApi(error, {
    acao: {
      carregar: 'carregar as categorias',
      criar: 'criar a categoria',
      renomear: 'renomear a categoria',
      alterar: 'alterar a situação da categoria',
    }[acao],
    naoEncontrado: 'Categoria não encontrada.',
    conflito: 'Esta operação conflita com o estado atual da categoria.',
  });
