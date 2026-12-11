import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from '../../core/config/api.config';
import { Servico, ServicoAtivacaoRequest, ServicoRequest } from './servico.model';

@Injectable({ providedIn: 'root' })
export class ServicoService {
  private readonly http = inject(HttpClient);
  private readonly url = `${inject(API_BASE_URL)}/api/servicos`;

  listar(incluirInativos = false): Observable<Servico[]> {
    return this.http.get<Servico[]>(this.url, {
      params: incluirInativos ? { incluirInativos: 'true' } : {},
    });
  }

  buscar(id: number): Observable<Servico> {
    return this.http.get<Servico>(`${this.url}/${id}`);
  }

  cadastrar(dados: ServicoRequest): Observable<Servico> {
    return this.http.post<Servico>(this.url, dados);
  }

  atualizar(id: number, dados: ServicoRequest): Observable<Servico> {
    return this.http.put<Servico>(`${this.url}/${id}`, dados);
  }

  desativar(id: number): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`);
  }

  alterarAtivacao(id: number, ativo: boolean): Observable<Servico> {
    const dados: ServicoAtivacaoRequest = { ativo };
    return this.http.patch<Servico>(`${this.url}/${id}/ativacao`, dados);
  }
}

export function mensagemDeErro(
  error: unknown,
  operacao: 'carregar' | 'salvar' | 'ativacao',
): string {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  if (status === 404) return 'Serviço não encontrado.';
  if (status === 400 && operacao === 'salvar')
    return 'Verifique os dados informados e tente novamente.';
  if (status === 0)
    return 'Não foi possível conectar ao servidor. Verifique sua conexão e tente novamente.';
  const acao = {
    carregar: 'carregar os dados',
    salvar: 'salvar o serviço',
    ativacao: 'alterar o status do serviço',
  };
  return `Não foi possível ${acao[operacao]}. Tente novamente em instantes.`;
}
